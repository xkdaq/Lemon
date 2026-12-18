#!/usr/bin/env python3
"""
把当前提交发布到线上服务器，切换成功后在后台「系统 → 发布记录」里自动登记。

用法（在仓库根目录）：
  python3 deploy/ship.py web             只发前端镜像（网页端 + 管理后台），后端不重启
  python3 deploy/ship.py server          只发后端（切换前先跑服务器上的 backup.sh）
  python3 deploy/ship.py all             前后端都发，先后端再前端
  python3 deploy/ship.py web --dry-run   只看会登记什么，不构建、不部署、不写库

流程：本地 docker buildx 构建 linux/amd64 镜像 → 打包上传（阿里云 Workbench CLI，经 OSS 中转）
→ 服务器上核对 sha256、docker load、旧镜像打 :prev、新镜像打 :latest、docker compose up
→ 后端等到 healthy、前端检查几个域名返回 200 → 登记发布记录。任何一步失败都会停下，不会登记。

登记规则：
- 只给这次有改动的端登记：网页端看 lemon-app/，管理后台看 lemon-admin/，后端看 lemon-server/，
  和该端「当前线上」那条记录的提交比，没有新提交就不登记
- 更新内容 = 这段时间里改到该目录的提交标题（不含合并提交），用「；」连起来
- 同一天里多次发布合并成一条：该端最新一条已发布记录是今天自动登记的，就把新内容追加进去、
  提交和发布时间改成这次的；否则版本号末位加一，新建一条（如 1.7 → 1.8）
- 小程序要在微信开发者工具上传、提审，不经过这里，仍在后台手动登记

服务器连接信息放在 deploy/ship.env.local（不进 git），格式见 deploy/ship.env.example。
"""
from __future__ import annotations

import argparse
import base64
import datetime as dt
import hashlib
import os
import re
import shlex
import subprocess
import sys
import tempfile
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
AUTO_REMARK = "部署时自动登记"
CONTENT_MAX = 1000

# 每个端：发布记录里的 target、对应目录、属于哪个镜像
TARGETS = {
    "webapp": {"name": "网页端", "target": "app", "dir": "lemon-app", "image": "web"},
    "admin": {"name": "管理后台", "target": "admin", "dir": "lemon-admin", "image": "web"},
    "server": {"name": "后端", "target": "server", "dir": "lemon-server", "image": "server"},
}


def die(msg: str) -> None:
    print(f"\n✗ {msg}", file=sys.stderr)
    sys.exit(1)


def step(msg: str) -> None:
    print(f"\n==> {msg}", flush=True)


def run(cmd: list[str], *, cwd: Path = ROOT, capture: bool = False, check: bool = True) -> str:
    r = subprocess.run(cmd, cwd=cwd, text=True, capture_output=capture)
    if check and r.returncode != 0:
        detail = (r.stderr or r.stdout or "").strip()[-2000:] if capture else ""
        die(f"命令失败（{r.returncode}）：{' '.join(cmd)}\n{detail}")
    return (r.stdout or "") if capture else ""


def git(*args: str) -> str:
    return run(["git", *args], capture=True).strip()


# ---------------------------------------------------------------- 配置


def load_config() -> dict[str, str]:
    cfg = {
        "WORKBENCH": str(Path.home() / ".local/bin/workbench"),
        "INSTANCE": "",
        "REMOTE_DIR": "/opt/lemon/deploy",
        "BRAND": "kaoyan",
        "MYSQL_CONTAINER": "lemon-mysql-1",
        "SERVER_CONTAINER": "lemon-server-1",
        "WEB_CONTAINER": "lemon-web-1",
        "HEALTH_URLS": "",
    }
    f = ROOT / "deploy/ship.env.local"
    if f.exists():
        for line in f.read_text(encoding="utf-8").splitlines():
            m = re.match(r"\s*([A-Z_]+)\s*=\s*(.*?)\s*$", line)
            if m and not line.lstrip().startswith("#"):
                cfg[m.group(1)] = m.group(2).strip("'\"")
    for k in cfg:
        if os.environ.get(f"SHIP_{k}"):
            cfg[k] = os.environ[f"SHIP_{k}"]
    cfg["WORKBENCH"] = os.path.expanduser(os.path.expandvars(cfg["WORKBENCH"]))
    if not cfg["INSTANCE"]:
        die("没配置服务器实例：复制 deploy/ship.env.example 为 deploy/ship.env.local 并填写 INSTANCE")
    if not Path(cfg["WORKBENCH"]).exists():
        die(f"找不到 Workbench CLI：{cfg['WORKBENCH']}")
    return cfg


# ---------------------------------------------------------------- 远程执行


class Remote:
    def __init__(self, cfg: dict[str, str]):
        self.cfg = cfg

    def exec(self, script: str, timeout: int = 120, check: bool = True) -> str:
        """在服务器上用 bash 执行一段脚本，返回输出；脚本经 base64 传过去，避免引号问题"""
        code, body = self.run(script, timeout)
        if check and code != 0:
            die(f"服务器上执行失败（退出码 {code}）：\n{body.strip()[-3000:]}")
        return body

    def run(self, script: str, timeout: int = 120) -> tuple[int, str]:
        """同 exec，但不退出，返回（退出码, 输出）；Workbench 连接断开、拿不到退出码时退出码是 -1"""
        b64 = base64.b64encode(script.encode()).decode()
        cmd = (
            f"echo {b64} | base64 -d > /root/.ship-step.sh && bash /root/.ship-step.sh; "
            f'echo "@@EXIT=$?"; rm -f /root/.ship-step.sh'
        )
        r = subprocess.run(
            [self.cfg["WORKBENCH"], "exec", "-i", self.cfg["INSTANCE"], "-c", cmd, "--timeout", str(timeout)],
            text=True,
            capture_output=True,
        )
        out = (r.stdout or "") + (r.stderr or "")
        m = re.search(r"@@EXIT=(\d+)", out)
        code = int(m.group(1)) if m else -1
        body = out[: m.start()] if m else out
        return code, body

    def sql(self, sql: str, timeout: int = 60) -> list[list[str]]:
        """执行 SQL，返回每行按制表符拆开的结果（只取 @@ROWS 之后的行）"""
        b64 = base64.b64encode(("SET NAMES utf8mb4;\n" + sql).encode()).decode()
        c = self.cfg["MYSQL_CONTAINER"]
        script = (
            f"echo {b64} | base64 -d > /root/.ship.sql\n"
            "echo @@ROWS\n"
            f"docker exec -i {c} sh -c 'MYSQL_PWD=\"$MYSQL_ROOT_PASSWORD\" mysql -uroot -N -B "
            "--default-character-set=utf8mb4 lemon' < /root/.ship.sql\n"
            "code=$?; rm -f /root/.ship.sql; exit $code\n"
        )
        out = self.exec(script, timeout=timeout)
        lines = out.split("@@ROWS", 1)[-1].splitlines()
        return [ln.split("\t") for ln in lines if ln.strip()]

    def upload(self, path: Path, retries: int = 3) -> None:
        for i in range(1, retries + 1):
            r = subprocess.run(
                [self.cfg["WORKBENCH"], "upload", str(path), "/root/", "-i", self.cfg["INSTANCE"], "-f"],
                text=True,
                capture_output=True,
            )
            if r.returncode == 0 and "Upload complete" in (r.stdout + r.stderr):
                return
            print(f"   上传失败，第 {i} 次：{(r.stderr or r.stdout).strip()[-300:]}")
            time.sleep(3)
        die(f"上传 {path.name} 失败")


# ---------------------------------------------------------------- 登记计划


def bump(version: str) -> str:
    """版本号末位数字加一：1.7 → 1.8，1.10 → 1.11；没有数字就从 1.0 开始"""
    m = re.search(r"(\d+)(?!.*\d)", version or "")
    if not m:
        return "1.0"
    return version[: m.start()] + str(int(m.group(1)) + 1) + version[m.end():]


def clip(text: str) -> str:
    return text if len(text) <= CONTENT_MAX else text[: CONTENT_MAX - 1] + "…"


def q(v) -> str:
    if v is None:
        return "NULL"
    return "'" + str(v).replace("\\", "\\\\").replace("'", "\\'") + "'"


def plan_records(remote: Remote, keys: list[str], sha: str) -> list[dict]:
    rows = remote.sql("SELECT id FROM mini_app WHERE type = 2 ORDER BY id LIMIT 1;")
    if not rows:
        die("线上没有网页端（mini_app.type = 2）的记录")
    webapp_id = rows[0][0]

    plans = []
    for key in keys:
        t = TARGETS[key]
        app_cond = f"app_id = {int(webapp_id)}" if key == "webapp" else "app_id IS NULL"
        last = remote.sql(
            "SELECT id, version, IFNULL(commit_hash, ''), DATE(released_at) = CURDATE(), IFNULL(remark, ''), "
            "REPLACE(REPLACE(IFNULL(content, ''), '\\t', ' '), '\\n', ' ') FROM app_release "
            f"WHERE deleted = 0 AND status = 3 AND target = {q(t['target'])} AND {app_cond} "
            "ORDER BY released_at DESC, id DESC LIMIT 1;"
        )
        last = last[0] if last else None
        prev = last[2] if last else ""
        known = bool(prev) and subprocess.run(
            ["git", "cat-file", "-e", f"{prev}^{{commit}}"], cwd=ROOT, capture_output=True
        ).returncode == 0
        if known:
            if git("rev-parse", prev) == git("rev-parse", sha):
                print(f"   {t['name']}：线上已经是 {sha}，不登记")
                continue
            subjects = git("log", "--no-merges", "--reverse", "--format=%s", f"{prev}..{sha}", "--", t["dir"]).splitlines()
            subjects = [s.strip() for s in subjects if s.strip()]
            if not subjects:
                print(f"   {t['name']}：{prev[:7]} 之后 {t['dir']}/ 没有改动，不登记")
                continue
        else:
            subjects = []
        content = "；".join(subjects) or f"部署 {sha}"
        plan = {"key": key, "name": t["name"], "target": t["target"],
                "app_id": int(webapp_id) if key == "webapp" else None, "subjects": subjects}
        if last and last[3] == "1" and last[4] == AUTO_REMARK:
            plan.update(action="merge", id=int(last[0]), version=last[1],
                        content=clip(f"{last[5]}；{content}" if last[5] else content))
        else:
            plan.update(action="insert", version=bump(last[1]) if last else "1.0", content=clip(content))
        plans.append(plan)
    return plans


def record_sql(plans: list[dict], sha: str) -> str:
    out = []
    for p in plans:
        if p["action"] == "merge":
            out.append(
                f"UPDATE app_release SET commit_hash = {q(sha)}, content = {q(p['content'])}, "
                f"released_at = NOW() WHERE id = {p['id']};"
            )
        else:
            out.append(
                "INSERT INTO app_release (target, app_id, version, commit_hash, content, status, released_at, remark) "
                f"VALUES ({q(p['target'])}, {q(p['app_id'])}, {q(p['version'])}, {q(sha)}, {q(p['content'])}, 3, NOW(), "
                f"{q(AUTO_REMARK)});"
            )
    return "\n".join(out)


def show_plans(plans: list[dict]) -> None:
    if not plans:
        print("   这次没有需要登记的端")
    for p in plans:
        verb = "合并进今天的" if p["action"] == "merge" else "新建"
        print(f"   {p['name']}：{verb} {p['version']}")
        for s in p["subjects"] or ["（线上记录里没有可比对的提交，内容写成「部署 <提交>」）"]:
            print(f"     · {s}")


# ---------------------------------------------------------------- 构建和切换


def build_image(service: str, sha: str, cfg: dict[str, str], workdir: Path) -> Path:
    tag = f"lemon-{service}:deploy-{sha}"
    if service == "web":
        cmd = ["docker", "buildx", "build", "--platform", "linux/amd64", "-f", "deploy/web.Dockerfile",
               "--build-arg", f"BRAND={cfg['BRAND']}", "-t", tag, "--load", "."]
    else:
        cmd = ["docker", "buildx", "build", "--platform", "linux/amd64", "-t", tag, "--load", "lemon-server"]
    log = workdir / f"build-{service}.log"
    with open(log, "w") as f:
        r = subprocess.run(cmd, cwd=ROOT, stdout=f, stderr=subprocess.STDOUT)
    if r.returncode != 0:
        die(f"构建 {tag} 失败，日志：{log}")
    tar = workdir / f"lemon-{service}-{sha}.tar.gz"
    with open(tar, "wb") as f:
        save = subprocess.Popen(["docker", "save", tag], stdout=subprocess.PIPE)
        gz = subprocess.run(["gzip"], stdin=save.stdout, stdout=f)
        save.wait()
    if save.returncode != 0 or gz.returncode != 0:
        die(f"打包镜像 {tag} 失败")
    return tar


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def switch(remote: Remote, service: str, sha: str, tar: Path, digest: str, cfg: dict[str, str]) -> None:
    d = shlex.quote(cfg["REMOTE_DIR"])
    name = tar.name
    lines = [
        "set -euo pipefail",
        "cd /root",
        f'[ "$(sha256sum {name} | cut -c1-64)" = "{digest}" ] || {{ echo "sha256 不一致"; exit 3; }}',
        f"gunzip -c {name} | docker load | tail -1",
        f"rm -f {name}",
        f"cd {d}",
    ]
    if service == "server":
        lines.append("./backup.sh")
    lines += [
        f"docker tag lemon-{service}:latest lemon-{service}:prev",
        f"docker tag lemon-{service}:deploy-{sha} lemon-{service}:latest",
        f"docker compose up -d --no-build --no-deps {service} 2>&1 | tail -2",
    ]
    if service == "server":
        c = shlex.quote(cfg["SERVER_CONTAINER"])
        lines += [
            "for i in $(seq 1 60); do",
            f"  s=$(docker inspect -f '{{{{.State.Health.Status}}}}' {c} 2>/dev/null || echo none)",
            '  [ "$s" = healthy ] && { echo "后端 healthy（$((i * 4)) 秒）"; exit 0; }',
            "  sleep 4",
            "done",
            'echo "后端 4 分钟内没变成 healthy"; exit 4',
        ]
    else:
        urls = cfg["HEALTH_URLS"].split()
        lines.append("sleep 4")
        for u in urls:
            lines.append(f'c=$(curl -s -o /dev/null -w "%{{http_code}}" {shlex.quote(u)}); echo "{u} $c"; '
                         f'[ "$c" = 200 ] || exit 5')
    code, out = remote.run("\n".join(lines) + "\n", timeout=420)
    print("   " + "\n   ".join(ln for ln in out.strip().splitlines() if ln.strip()))
    if code == -1:
        # Workbench 连接中途断了（比如同时还有别的 workbench 命令在跑），服务器上的脚本可能已经做完：单独再查一次
        print("   Workbench 连接断开，单独检查切换结果…")
        verify_switch(remote, service, sha, cfg)
    elif code != 0:
        die(f"切换 {service} 失败（退出码 {code}），看上面的输出；回滚用 lemon-{service}:prev")


def verify_switch(remote: Remote, service: str, sha: str, cfg: dict[str, str]) -> None:
    """确认容器已经换成 deploy-<sha> 的镜像：后端等到 healthy，前端检查域名返回 200。查不了或不对就停下"""
    c = shlex.quote(cfg["SERVER_CONTAINER"] if service == "server" else cfg["WEB_CONTAINER"])
    lines = [
        f"want=$(docker image inspect -f '{{{{.Id}}}}' lemon-{service}:deploy-{sha})",
        f"have=$(docker inspect -f '{{{{.Image}}}}' {c})",
        '[ "$want" = "$have" ] || { echo "容器还不是新镜像"; exit 6; }',
    ]
    if service == "server":
        lines += [
            "for i in $(seq 1 30); do",
            f"  s=$(docker inspect -f '{{{{.State.Health.Status}}}}' {c} 2>/dev/null || echo none)",
            '  [ "$s" = healthy ] && { echo "已是新镜像，后端 healthy"; exit 0; }',
            "  sleep 4",
            "done",
            'echo "后端还没变成 healthy"; exit 4',
        ]
    else:
        for u in cfg["HEALTH_URLS"].split():
            lines.append(f'c=$(curl -s -o /dev/null -w "%{{http_code}}" {shlex.quote(u)}); echo "{u} $c"; '
                         f'[ "$c" = 200 ] || exit 5')
        lines.append('echo "已是新镜像"')
    for attempt in range(1, 6):
        code, out = remote.run("\n".join(lines) + "\n", timeout=180)
        if code == 0:
            print("   " + "\n   ".join(ln for ln in out.strip().splitlines() if ln.strip()))
            return
        if code != -1:
            die(f"切换后检查不通过（退出码 {code}）：{out.strip()[-500:]}；回滚用 lemon-{service}:prev")
        print(f"   第 {attempt} 次检查连接又断了，10 秒后重试")
        time.sleep(10)
    die(f"连不上服务器，确认不了 {service} 有没有切换成功；请到服务器上看 docker ps，再决定要不要手动登记发布记录")


# ---------------------------------------------------------------- 主流程


def main() -> None:
    ap = argparse.ArgumentParser(description="发布到线上并自动登记发布记录")
    ap.add_argument("what", choices=["web", "server", "all"], help="发前端、后端，还是都发")
    ap.add_argument("--dry-run", action="store_true", help="只看会登记什么，不构建、不部署、不写库")
    ap.add_argument("--allow-dirty", action="store_true", help="工作区有未提交改动也继续（镜像会和提交不一致，不建议）")
    args = ap.parse_args()

    cfg = load_config()
    remote = Remote(cfg)
    services = ["server", "web"] if args.what == "all" else [args.what]
    keys = [k for k, t in TARGETS.items() if t["image"] in services]

    step("检查代码")
    sha = git("rev-parse", "--short=7", "HEAD")
    branch = git("rev-parse", "--abbrev-ref", "HEAD")
    print(f"   {branch} @ {sha}  {git('log', '-1', '--format=%s')}")
    if git("status", "--porcelain") and not args.allow_dirty:
        die("工作区有未提交的改动：先提交，镜像要和提交对得上（确实要发就加 --allow-dirty）")
    if not git("branch", "-r", "--contains", "HEAD"):
        print("   注意：这个提交还没推送到远程")

    step("看线上各端的最新记录，算出要登记的内容")
    plans = plan_records(remote, keys, sha)
    show_plans(plans)
    sql = record_sql(plans, sha)
    if args.dry_run:
        print("\n（--dry-run：到此为止。会执行的 SQL：）\n" + (sql or "（无）"))
        return

    work = Path(tempfile.mkdtemp(prefix="lemon-ship-"))
    for service in services:
        step(f"构建 lemon-{service}:deploy-{sha}")
        tar = build_image(service, sha, cfg, work)
        digest = sha256(tar)
        print(f"   {tar.name} {tar.stat().st_size / 1e6:.1f} MB  sha256 {digest[:12]}…")

        step(f"上传 {tar.name}")
        remote.upload(tar)

        step(f"切换 {service}" + ("（先备份数据库）" if service == "server" else ""))
        switch(remote, service, sha, tar, digest, cfg)
        tar.unlink(missing_ok=True)

        # 每个镜像切换成功就登记它的端，后面的步骤失败也不影响已经上线的这部分
        mine = [p for p in plans if TARGETS[p["key"]]["image"] == service]
        if mine:
            step("登记发布记录")
            remote.sql(record_sql(mine, sha))
            for p in mine:
                print(f"   {p['name']} {p['version']}（{'合并进今天的记录' if p['action'] == 'merge' else '新建'}）")

    print(f"\n✓ 发布完成：{', '.join(services)} → deploy-{sha}（{dt.datetime.now():%m-%d %H:%M}）")
    print(f"  回滚：服务器 {cfg['REMOTE_DIR']} 下 docker tag lemon-<服务>:prev lemon-<服务>:latest，"
          "再 docker compose up -d --no-build --no-deps <服务>，并在发布记录里把这条标成「已回退」")


if __name__ == "__main__":
    main()
