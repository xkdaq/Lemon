#!/usr/bin/env python3
"""
Lemon 端到端回归测试（只依赖 Python 3 标准库）。

全程通过 HTTP 接口操作：自己创建测试题库 / 题目，跑完主流程后清理题库数据。可以对开发环境或部署后的环境运行。

测试用户：注册需要短信验证码，脚本不再自己注册，而是用一个专门的回归测试账号（--user，手机号或用户名）。
每个环境先在用户端正常注册一个这样的账号（之后不要拿它做别的事）。每次运行时：
管理员启用它 → 后台重置密码拿到一次性临时密码 → 用临时密码登录 → 开通测试题库所在模块 1 天 → 跑完后取消模块、禁用账号。
所以这个账号平时是禁用状态、密码随机，不怕泄露；统计类检查按运行前后的差值判断，可以反复使用。

用法：
  # 开发环境（后端 8080 直连）
  python3 scripts/e2e/regression.py --base http://localhost:8080 --admin-password admin123 --user 19900000000

  # 部署环境（经 Nginx，按域名区分站点）
  python3 scripts/e2e/regression.py --base https://www.example.com --admin-base https://admin.example.com \\
      --api-base https://api.example.com --admin-password '***' --user <回归测试账号>

  # 多品牌 ip 模式（宝塔反代前，直接打本机端口；小程序域名和用户端同一个端口，不检查站点隔离）
  python3 scripts/e2e/regression.py --base http://127.0.0.1:8092 --admin-base http://127.0.0.1:8093 \\
      --admin-password '***' --user <回归测试账号>

  # 本地起的部署栈（同一端口，用 Host 头区分站点）
  python3 scripts/e2e/regression.py --base http://127.0.0.1:18080 --host www.lemon.test \\
      --admin-host admin.lemon.test --api-host api.lemon.test --admin-password '***' --user <回归测试账号>
"""
import argparse
import json
import ssl
import struct
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
import zlib

passed = 0
failed = 0


def check(desc, cond, detail=""):
    global passed, failed
    if cond:
        passed += 1
        print(f"  ok    {desc}")
    else:
        failed += 1
        print(f"  FAIL  {desc}  {str(detail)[:300]}")


SSL_CONTEXT = None


class Site:
    """一个站点（用户端 / 管理端 / 小程序接口域名）"""

    def __init__(self, base, host=None):
        self.base = base.rstrip("/")
        self.host = host
        self.token = None

    def origin(self):
        """浏览器会带的 Origin：scheme://host[:port]"""
        scheme, rest = self.base.split("://", 1)
        hostport = rest.split("/", 1)[0]
        if self.host:
            port = hostport.split(":", 1)[1] if ":" in hostport else None
            hostport = self.host + (f":{port}" if port else "")
        return f"{scheme}://{hostport}"

    def raw(self, method, path, body=None, headers=None):
        h = dict(headers or {})
        if self.host:
            h["Host"] = self.host
        # 和浏览器一样带上 Origin（同源请求也会带），用来发现反向代理丢端口导致的跨域误判
        h.setdefault("Origin", self.origin())
        if self.token:
            h["Authorization"] = "Bearer " + self.token
        req = urllib.request.Request(self.base + path, method=method, data=body, headers=h)
        try:
            with urllib.request.urlopen(req, timeout=30, context=SSL_CONTEXT) as resp:
                return resp.status, resp.headers, resp.read()
        except urllib.error.HTTPError as e:
            return e.code, e.headers, e.read()

    def call(self, method, path, data=None):
        body = json.dumps(data).encode() if data is not None else None
        status, _, content = self.raw(method, path, body, {"Content-Type": "application/json"})
        try:
            return json.loads(content)
        except ValueError:
            return {"code": -status, "msg": content[:120].decode(errors="replace")}

    def upload(self, path, filename, content, content_type, fields=None):
        boundary = uuid.uuid4().hex
        parts = []
        for k, v in (fields or {}).items():
            parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{k}"\r\n\r\n{v}\r\n'.encode())
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{filename}"\r\n'
                     f'Content-Type: {content_type}\r\n\r\n'.encode() + content + b"\r\n")
        parts.append(f"--{boundary}--\r\n".encode())
        status, _, resp = self.raw("POST", path, b"".join(parts), {"Content-Type": f"multipart/form-data; boundary={boundary}"})
        return json.loads(resp)


def png(w=8, h=8):
    rows = b"".join(b"\x00" + bytes((245, 184, 0)) * w for _ in range(h))
    chunk = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))


def ok(resp, what):
    if resp.get("code") != 0:
        raise SystemExit(f"准备数据失败：{what} → {resp}")
    return resp.get("data")


def main():
    ap = argparse.ArgumentParser(description="Lemon 端到端回归测试")
    ap.add_argument("--base", required=True, help="用户端地址（www 或开发环境后端）")
    ap.add_argument("--admin-base", help="管理端地址，默认同 --base")
    ap.add_argument("--api-base", help="小程序接口域名地址，可选")
    ap.add_argument("--host", help="用户端 Host 头（同端口多站点时用）")
    ap.add_argument("--admin-host")
    ap.add_argument("--api-host")
    ap.add_argument("--admin-user", default="admin")
    ap.add_argument("--admin-password", required=True)
    ap.add_argument("--user", required=True,
                    help="回归测试专用的用户端账号（手机号或用户名），需事先在用户端注册；脚本会重置它的密码，结束后禁用")
    ap.add_argument("--insecure", action="store_true", help="不校验 HTTPS 证书（仅用于自签名证书的测试环境）")
    args = ap.parse_args()
    if args.insecure:
        global SSL_CONTEXT
        SSL_CONTEXT = ssl._create_unverified_context()

    app = Site(args.base, args.host)
    admin = Site(args.admin_base or args.base, args.admin_host or args.host)
    # 小程序接口域名：未单独给地址时与用户端同一地址（靠 Host 头区分）
    api = Site(args.api_base or args.base, args.api_host) if args.api_base or args.api_host else None
    via_nginx = bool(args.admin_base or args.admin_host)
    tag = f"[e2e-{time.strftime('%m%d%H%M%S')}]"

    print("== 管理端登录")
    r = admin.call("POST", "/api/admin/auth/login", {"username": args.admin_user, "password": args.admin_password})
    admin.token = ok(r, "管理员登录")["token"]
    check("管理员登录、获取角色", "super_admin" in admin.call("GET", "/api/admin/auth/info")["data"]["roles"])

    created = {"banks": [], "courses": [], "chapters": [], "questions": []}
    user_id = None
    granted = False
    # 购买流程（只在后端 mock 模式跑）：建的套餐、模块原来的购买开关
    pay_plan = None
    pay_enabled_before = None
    # 分销流程临时改的最低提现金额（结束时还原）
    min_withdraw_before = None
    try:
        print("== 准备测试数据（管理端接口）")
        module_id = ok(admin.call("GET", "/api/admin/modules"), "模块")[0]["id"]
        bank = ok(admin.call("POST", "/api/admin/banks", {"moduleId": module_id, "name": f"{tag} 科目型", "type": 1}), "题库")
        created["banks"].append(bank)
        course = ok(admin.call("POST", "/api/admin/courses", {"bankId": bank, "name": f"{tag} 科目"}), "科目")
        created["courses"].append(course)
        chapter = ok(admin.call("POST", "/api/admin/chapters", {"bankId": bank, "courseId": course, "name": f"{tag} 第一章"}), "章节")
        created["chapters"].append(chapter)
        paper_bank = ok(admin.call("POST", "/api/admin/banks", {"moduleId": module_id, "name": f"{tag} 试卷型", "type": 2}), "试卷题库")
        created["banks"].append(paper_bank)
        paper = ok(admin.call("POST", "/api/admin/chapters", {"bankId": paper_bank, "name": f"{tag} 模拟卷", "timeLimit": 60, "totalScore": 10}), "试卷")
        created["chapters"].append(paper)

        img = admin.upload("/api/admin/files/upload", "e2e.png", png(), "image/png")
        check("上传图片", img.get("code") == 0, img)
        img_url = img["data"]["url"]
        abcd = [{"content": c} for c in ("甲", "乙", "丙", "丁")]
        qs = [
            (chapter, {"type": 1, "stem": f"<p>{tag} 单选</p><img src=\"{img_url}\">", "options": abcd, "answer": "B", "analysis": "<p>选 B</p>"}),
            (chapter, {"type": 2, "stem": f"<p>{tag} 多选</p>", "options": abcd, "answer": "ACD"}),
            (chapter, {"type": 3, "stem": f"<p>{tag} 判断</p>", "answer": "对"}),
            (paper, {"type": 1, "stem": f"<p>{tag} 卷-单选</p>", "options": abcd, "answer": "A", "score": 4}),
            (paper, {"type": 2, "stem": f"<p>{tag} 卷-多选</p>", "options": abcd, "answer": "BC", "score": 6}),
            (paper, {"type": 4, "stem": f"<p>{tag} 卷-主观</p>", "analysis": "<p>参考答案</p>", "score": 0}),
        ]
        ids = []
        for ch, q in qs:
            ids.append(ok(admin.call("POST", "/api/admin/questions", {"chapterId": ch, **q}), "题目"))
        created["questions"] = ids
        q_single, q_multi, q_judge, p_single, p_multi, p_subj = ids
        check("XSS 过滤", "<script" not in admin.call("GET", f"/api/admin/questions/{q_single}")["data"]["stem"])
        status, headers, _ = admin.raw("GET", "/api/admin/questions/import-template")
        check("下载导入模板", status == 200 and "spreadsheetml" in headers.get("Content-Type", ""), status)

        print("== 静态资源与站点隔离")
        status, headers, body = app.raw("GET", img_url)
        check("用户端可访问上传的图片", status == 200 and body.startswith(b"\x89PNG"), status)
        if via_nginx:
            status, _, _ = app.raw("GET", "/uploads/../../etc/passwd")
            check("上传目录不能路径穿越", status in (400, 404), status)
            status, _, _ = app.raw("GET", "/uploads/evil.html")
            check("上传目录只放行图片", status == 404, status)
            check("用户端域名访问不到管理接口（404）", app.raw("GET", "/api/admin/auth/info")[0] == 404)
            check("管理端域名访问不到用户端接口（404）", admin.raw("GET", "/api/app/home")[0] == 404)
            status, _, body = app.raw("GET", "/")
            check("用户端首页", status == 200 and b"<div id=\"app\"" in body, status)
            status, headers, body = admin.raw("GET", "/content/questions")
            check("管理端 history 路由回落 index.html", status == 200 and b"<div id=\"app\">" in body, status)
            check("管理端页面带安全头（防点击劫持、nosniff）",
                  headers.get("X-Frame-Options") == "DENY" and headers.get("X-Content-Type-Options") == "nosniff", dict(headers))
            if admin.base.startswith("https"):
                check("HTTPS 带 HSTS", "max-age" in (headers.get("Strict-Transport-Security") or ""), dict(headers))
            status, headers, _ = app.raw("GET", img_url)
            check("图片带缓存和 nosniff", "max-age" in (headers.get("Cache-Control") or "")
                  and headers.get("X-Content-Type-Options") == "nosniff", dict(headers))
            status, _, body = app.raw("GET", "/actuator/health")
            check("健康检查端点不对外", b'"UP"' not in body, status)
            # 小程序域名和用户端是同一个地址时（ip 模式直连端口）没有站点隔离可查
            if api and (api.base, api.host) != (app.base, app.host):
                check("小程序域名只开放 /api/app", api.raw("GET", "/")[0] == 404 and api.call("GET", "/api/app/home")["code"] == 0)

        print("== 测试用户与首页")
        users = ok(admin.call("GET", "/api/admin/app-users?keyword=" + urllib.parse.quote(args.user)), "查找测试用户")["list"]
        matched = [u for u in users if args.user in (u.get("phone"), u.get("username"))] or (users if len(users) == 1 else [])
        if not matched:
            raise SystemExit(f"准备数据失败：找不到测试用户 {args.user}，先在用户端注册一个回归测试专用账号")
        user_id = matched[0]["id"]
        ok(admin.call("PUT", f"/api/admin/app-users/{user_id}/status", {"status": 1}), "启用测试用户")
        temp_pwd = ok(admin.call("POST", f"/api/admin/app-users/{user_id}/reset-password"), "重置测试用户密码")["password"]
        app.token = ok(app.call("POST", "/api/app/auth/login", {"account": args.user, "password": temp_pwd}), "测试用户登录")["token"]
        # 考试等需要模块已激活：给测试用户开通测试题库所在模块 1 天，结束时取消
        ok(admin.call("POST", f"/api/admin/app-users/{user_id}/access/grant",
                      {"moduleId": module_id, "days": 1, "remark": f"{tag} 回归测试"}), "开通模块")
        granted = True
        # 账号会反复使用：统计、错题、收藏按运行前后的差值检查
        stats0 = ok(app.call("GET", "/api/app/user/stats"), "读取统计")
        wrong0 = sum(g["count"] for g in ok(app.call("GET", "/api/app/wrongs/groups"), "读取错题集"))
        home = app.call("GET", "/api/app/home")["data"]
        check("首页模块", any(m["id"] == module_id for m in home["modules"]))
        chapters = app.call("GET", f"/api/app/banks/{bank}/chapters?courseId={course}")["data"]
        check("章节题量 3", chapters[0]["questionCount"] == 3, chapters)

        print("== 练习模式")
        s = app.call("POST", "/api/app/sessions", {"chapterId": chapter, "mode": 1})["data"]
        check("开始练习", s["questionIds"] == [q_single, q_multi, q_judge], s)
        items = app.call("GET", f"/api/app/sessions/{s['id']}/questions?ids={q_single}")["data"]
        check("作答前不返回答案", "answer" not in items[0])
        r = app.call("POST", f"/api/app/sessions/{s['id']}/answers", {"questionId": q_single, "answer": "A"})["data"]
        check("答错返回正确答案", r["correct"] is False and r["answer"] == "B", r)
        r = app.call("POST", f"/api/app/sessions/{s['id']}/answers", {"questionId": q_multi, "answer": "DCA"})["data"]
        check("多选乱序判对", r["correct"] is True, r)
        app.call("POST", f"/api/app/sessions/{s['id']}/answers", {"questionId": q_judge, "answer": "A"})
        res = app.call("POST", f"/api/app/sessions/{s['id']}/submit")["data"]
        check("练习结果 3 题对 2", res["correct"] == 2 and res["wrongQuestionIds"] == [q_single], res)
        ch = app.call("GET", f"/api/app/banks/{bank}/chapters?courseId={course}")["data"][0]
        check("章节进度", ch["doneCount"] == 3 and ch["correctCount"] == 2, ch)

        print("== 考试模式")
        e = app.call("POST", "/api/app/sessions", {"chapterId": paper, "mode": 3})["data"]
        check("开考计时", e.get("timeLimit") == 60 and (e.get("remainingSeconds") or 0) > 3500, e)
        r = app.call("POST", f"/api/app/sessions/{e['id']}/answers", {"questionId": p_single, "answer": "A"})["data"]
        check("考试作答不公布对错", r.get("correct") is None, r)
        app.call("POST", f"/api/app/sessions/{e['id']}/answers", {"questionId": p_multi, "answer": "B"})
        res = app.call("POST", f"/api/app/sessions/{e['id']}/submit")["data"]
        # 分值由模块的计分规则决定（不同环境可能改过），只检查单选对、多选错时得部分分
        check("交卷判分", res["correct"] == 1 and res["answered"] == 2 and 0 < res["score"] < res["totalScore"], res)

        print("== 错题集 / 收藏集")
        groups = app.call("GET", "/api/app/wrongs/groups")["data"]
        check("错题集新增 2 题", sum(g["count"] for g in groups) - wrong0 == 2, groups)
        w = app.call("POST", "/api/app/wrongs/practice", {"bankId": bank})["data"]
        check("错题重练", w["mode"] == 4 and w["questionIds"] == [q_single], w)
        app.call("POST", f"/api/app/sessions/{w['id']}/answers", {"questionId": q_single, "answer": "B"})
        app.call("POST", f"/api/app/sessions/{w['id']}/submit")
        check("收藏", app.call("POST", f"/api/app/favorites/{p_subj}")["code"] == 0)
        f = app.call("POST", "/api/app/favorites/practice", {})["data"]
        check("收藏练习", f["mode"] == 5 and f["questionIds"] == [p_subj], f)
        check("移出错题", app.call("DELETE", f"/api/app/wrongs/{p_multi}")["code"] == 0)

        print("== 统计与反馈")
        st = app.call("GET", "/api/app/user/stats")["data"]
        check("统计", st["answerTotal"] - stats0["answerTotal"] == 6 and st["favoriteCount"] - stats0["favoriteCount"] == 1
              and st["wrongCount"] - stats0["wrongCount"] == 1 and st["streakDays"] >= 1, {"before": stats0, "after": st})
        fid = app.call("POST", "/api/app/feedback", {"type": 1, "questionId": q_single, "content": f"{tag} 纠错"})["data"]
        check("提交纠错", isinstance(fid, int))
        check("管理端回复", admin.call("PUT", f"/api/admin/feedback/{fid}", {"reply": "已处理", "status": 1})["code"] == 0)
        mine = app.call("GET", "/api/app/feedback/mine")["data"]["list"]
        check("用户看到回复", mine[0]["reply"] == "已处理", mine)

        print("== 权限")
        saved, admin.token = admin.token, app.token
        check("用户 token 访问管理接口 → 401", admin.call("GET", "/api/admin/questions")["code"] == 401)
        admin.token = saved

        print("== 小程序消息推送入口")
        # 微信推送（虚拟支付发货 / 退款）走小程序接口域名的 /api/wx/message：没签名应是 403，404 说明 Nginx 没放行
        push_site = api or app
        status, _, _ = push_site.raw("GET", "/api/wx/message?signature=x&timestamp=1&nonce=1&echostr=e2e")
        check("消息推送地址可达且校验签名（403）", status == 403, status)

        # 购买：只有后端是 mock 模式（开发环境、没配小程序 AppID）才跑，线上不会创建套餐、不会动购买开关
        probe = app.call("POST", "/api/app/auth/wx-silent-login", {"code": "mock:e2e-probe"})
        if probe.get("code") == 0:
            print("== 购买与退款（mock 模式）")
            pay_enabled_before = ok(admin.call("GET", f"/api/admin/modules/{module_id}/plans"), "购买设置")["payEnabled"]
            pay_plan = ok(admin.call("POST", f"/api/admin/modules/{module_id}/plans",
                                     {"name": f"{tag} 7 天", "price": 100, "validityType": 1, "validDays": 7,
                                      "wxProductId": "e2e_7d", "status": 1}), "新建套餐")
            ok(admin.call("PUT", f"/api/admin/modules/{module_id}/pay-enabled", {"enabled": True}), "开启购买")
            plans = ok(app.call("GET", f"/api/app/modules/{module_id}/plans"), "用户端套餐")
            check("用户端看到套餐", any(p["id"] == pay_plan for p in plans["plans"]), plans)
            before = plans["currentExpire"]
            order = ok(app.call("POST", "/api/app/orders", {"planId": pay_plan, "wxCode": "mock:e2e", "platform": "android"}), "下单")
            check("下单返回支付参数（mock）", order["payParams"]["mock"] is True and json.loads(order["payParams"]["signData"])["goodsPrice"] == 100, order)
            no = order["orderNo"]
            ok(app.call("POST", f"/api/app/orders/{no}/mock-pay"), "模拟支付")
            o = ok(app.call("GET", f"/api/app/orders/{no}"), "订单详情")
            check("支付后开通并顺延", o["status"] == 1 and o["accessAfter"] and (before is None or o["accessAfter"] > before), o)
            # 默认不开放用户申请退款（app.refund_days = 0），客服在后台订单详情里退
            check("用户不能自助申请退款", o["canRefund"] is False and "联系客服" in (o["refundHint"] or ""), o)
            oid = ok(admin.call("GET", f"/api/admin/orders?keyword={no}"), "后台订单列表")["list"][0]["id"]
            ok(admin.call("POST", f"/api/admin/orders/{oid}/refund", {"remark": f"{tag} 回归测试"}), "后台退款")
            o = ok(app.call("GET", f"/api/app/orders/{no}"), "退款后订单")
            after = ok(app.call("GET", f"/api/app/modules/{module_id}/plans"), "退款后套餐")["currentExpire"]
            check("退款完成并收回时长", o["status"] == 4 and o["refundAmount"] == 100 and after == before, {"order": o, "before": before, "after": after})

            print("== 分销（mock 模式）")
            # 测试账号设为分销用户（已经是就临时改成 100% 并启用，结束后还原），新用户带邀请码注册 → 购买 → 分成 → 提现 → 标记已打款
            ds = [d for d in ok(admin.call("GET", "/api/admin/distributors?keyword=" + urllib.parse.quote(args.user)), "分销用户")["list"]
                  if d["user"] and d["user"]["id"] == user_id]
            if ds:
                dist_id = ds[0]["id"]
                dist_restore = {"ratio": ds[0]["ratio"], "status": ds[0]["status"], "remark": ds[0]["remark"]}
                ok(admin.call("PUT", f"/api/admin/distributors/{dist_id}", {"ratio": 100, "status": 1, "remark": ds[0]["remark"]}), "启用分销")
            else:
                dist_id = ok(admin.call("POST", "/api/admin/distributors", {"userId": user_id, "ratio": 100, "remark": "回归测试"}), "设为分销用户")
                dist_restore = {"status": 0, "remark": "回归测试"}
            dist_before = ok(app.call("GET", "/api/app/dist/me"), "分销中心")
            check("分销中心可见", dist_before is not None and len(dist_before["inviteCode"]) == 6, dist_before)
            buyer = Site(app.base, app.host)
            buyer.token = ok(buyer.call("POST", "/api/app/auth/wx-login", {"code": f"mock:e2e-buyer-{uuid.uuid4().hex[:8]}",
                                                                         "phoneCode": "19" + str(int(time.time() * 1000))[-9:],
                                                                         "inviterCode": dist_before["inviteCode"]}), "被邀请人注册")["token"]
            check("被邀请人绑定邀请人", ok(buyer.call("GET", "/api/app/user/me"), "被邀请人")["inviterId"] == user_id)
            bo = ok(buyer.call("POST", "/api/app/orders", {"planId": pay_plan, "wxCode": "mock:e2e-buyer", "platform": "android"}), "被邀请人下单")
            ok(buyer.call("POST", f"/api/app/orders/{bo['orderNo']}/mock-pay"), "被邀请人支付")
            dist_after = ok(app.call("GET", "/api/app/dist/me"), "分销中心")
            check("分成 = 实付 × 100%（1 元）", dist_after["totals"]["commission"] - dist_before["totals"]["commission"] == 100, dist_after["totals"])
            # 最低提现临时调到 1 元，提这 1 元：先拒绝一次（金额回到余额），再申请并标记已打款
            min_withdraw_before = next(c["configValue"] for c in ok(admin.call("GET", "/api/admin/configs"), "系统参数")
                                       if c["configKey"] == "dist.min_withdraw")
            ok(admin.call("PUT", "/api/admin/configs/dist.min_withdraw", {"value": "1"}), "最低提现改为 1 元")
            if dist_after["totals"]["balance"] >= 100:
                wid = ok(app.call("POST", "/api/app/dist/withdrawals", {"amount": 100, "method": 2, "account": "e2e@example.com", "realName": "回归测试"}), "申请提现")
                check("提现审核中扣余额", ok(app.call("GET", "/api/app/dist/me"), "分销中心")["totals"]["balance"] == dist_after["totals"]["balance"] - 100)
                check("同时只能有一笔在审核", "审核中" in (app.call("POST", "/api/app/dist/withdrawals", {"amount": 100, "method": 1, "account": "e2e"}).get("msg") or ""))
                ok(admin.call("POST", f"/api/admin/withdrawals/{wid}/reject", {"reason": f"{tag} 回归测试"}), "拒绝提现")
                check("拒绝后金额回到余额", ok(app.call("GET", "/api/app/dist/me"), "分销中心")["totals"]["balance"] == dist_after["totals"]["balance"])
                wid = ok(app.call("POST", "/api/app/dist/withdrawals", {"amount": 100, "method": 1, "account": "e2e"}), "再次申请提现")
                ok(admin.call("POST", f"/api/admin/withdrawals/{wid}/paid", {"note": f"{tag} 回归测试"}), "标记已打款")
                check("提现已打款", ok(app.call("GET", "/api/app/dist/me"), "分销中心")["totals"]["withdrawn"] - dist_after["totals"]["withdrawn"] == 100)
            else:
                check("余额够提现（之前的退款扣回可能让余额为负）", False, dist_after["totals"])
            ok(admin.call("PUT", f"/api/admin/distributors/{dist_id}", dist_restore), "还原分销设置")
        else:
            print("== 购买与退款：后端不是 mock 模式，跳过")
    finally:
        print("== 清理测试数据")
        if created["questions"]:
            admin.call("POST", "/api/admin/questions/batch-delete", {"ids": created["questions"]})
        for c in created["chapters"]:
            admin.call("DELETE", f"/api/admin/chapters/{c}")
        for c in created["courses"]:
            admin.call("DELETE", f"/api/admin/courses/{c}")
        for b in created["banks"]:
            admin.call("DELETE", f"/api/admin/banks/{b}")
        left = [b for b in admin.call("GET", "/api/admin/banks?keyword=" + urllib.parse.quote(tag))["data"]["list"]]
        check("测试题库已删除", not left, left)
        if min_withdraw_before is not None:
            admin.call("PUT", "/api/admin/configs/dist.min_withdraw", {"value": min_withdraw_before})
        if pay_plan:
            admin.call("DELETE", f"/api/admin/plans/{pay_plan}")
            admin.call("PUT", f"/api/admin/modules/{module_id}/pay-enabled", {"enabled": bool(pay_enabled_before)})
        if granted:
            check("取消测试用户的模块权限", admin.call("POST", f"/api/admin/app-users/{user_id}/access/revoke",
                                                {"moduleId": module_id, "remark": f"{tag} 回归测试结束"})["code"] == 0)
        if user_id:
            check("测试用户已禁用", admin.call("PUT", f"/api/admin/app-users/{user_id}/status", {"status": 0})["code"] == 0)

    print(f"\n通过 {passed}，失败 {failed}")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
