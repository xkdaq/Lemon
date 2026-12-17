<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { getGroups, kindLabel, wrongExportUrl, type Group, type Kind, type Scope } from '@/api/collection'
import { downloadFile } from '@/utils/download'
import { isLoggedIn } from '@/utils/auth'
import EmptyState from './EmptyState.vue'

/**
 * 收藏集 / 错题集首页（两个 Tab 共用）：按模块切换，展示 题库 → 章节 分组和题数，
 * 可以整体练习、按章节练习，或进入列表逐题查看。
 */
const props = defineProps<{ kind: Kind }>()

const loggedIn = ref(false)
const groups = ref<Group[]>([])
const activeModuleId = ref<number>()
const loaded = ref(false)

const activeModule = computed(() => groups.value.find((g) => g.id === activeModuleId.value) ?? groups.value[0])
const total = computed(() => groups.value.reduce((sum, g) => sum + g.count, 0))
const label = computed(() => kindLabel[props.kind])

async function load() {
  loggedIn.value = isLoggedIn()
  if (!loggedIn.value) {
    groups.value = []
    loaded.value = true
    return
  }
  groups.value = await getGroups(props.kind)
  if (!groups.value.some((g) => g.id === activeModuleId.value)) {
    activeModuleId.value = groups.value[0]?.id
  }
  loaded.value = true
}

// 页面生命周期只在页面组件里可靠，由所在页面在 onShow / 下拉刷新时调用
onMounted(load)
defineExpose({ load })

function practice(scope: Scope) {
  const q = Object.entries(scope).filter(([, v]) => v).map(([k, v]) => `${k}=${v}`).join('&')
  uni.navigateTo({ url: `/pages/practice/index?kind=${props.kind}${q ? `&${q}` : ''}` })
}

function openList(scope: Scope, title: string) {
  const q = Object.entries(scope).filter(([, v]) => v).map(([k, v]) => `${k}=${v}`).join('&')
  uni.navigateTo({ url: `/pages/collection/list?kind=${props.kind}&title=${encodeURIComponent(title)}&${q}` })
}

const goLogin = () => uni.navigateTo({ url: '/pages/login/index' })
const goHome = () => uni.switchTab({ url: '/pages/index/index' })

/** 把题库名开头的【27版】【真题】拆成前置小标，消除全角括号左侧缩进并缩短标题 */
function splitName(name: string): { tag: string; title: string } {
  const m = /^【([^】]{1,8})】\s*(.+)$/.exec(name)
  return m ? { tag: m[1], title: m[2] } : { tag: '', title: name }
}

/** 题库下的章节：有科目这一层时展开成 科目 → 章节 */
function sections(bank: Group): { course: Group | null; chapters: Group[] }[] {
  const kids = bank.children ?? []
  if (kids.length && kids[0].level === 'course') {
    return kids.map((c) => ({ course: c, chapters: c.children ?? [] }))
  }
  return [{ course: null, chapters: kids }]
}

/** 导出 Word：底部面板选择答案解析放在哪里 */
const exportBank = ref<Group | null>(null)
const exporting = ref(false)

async function doExport(answers: 'inline' | 'end') {
  const bank = exportBank.value
  if (!bank || exporting.value) return
  exporting.value = true
  uni.showLoading({ title: '正在生成…', mask: true })
  try {
    await downloadFile(wrongExportUrl(bank.id, answers), `${bank.name}-错题.docx`)
    exportBank.value = null
  } catch (e) {
    uni.showToast({ title: (e as Error).message || '导出失败', icon: 'none' })
  } finally {
    uni.hideLoading()
    exporting.value = false
  }
}
</script>

<template>
  <view>
    <EmptyState
      v-if="!loggedIn && loaded"
      icon="lock"
      :title="`登录后查看${label}`"
      desc="做题进度、收藏与错题会自动同步到你的账号"
      action-text="去登录"
      @action="goLogin"
    />

    <EmptyState
      v-else-if="loaded && !groups.length"
      :icon="kind === 'favorite' ? 'favorite' : 'wrong'"
      :positive="kind === 'wrong'"
      :title="kind === 'favorite' ? '还没有收藏题目' : '暂无错题'"
      :desc="kind === 'favorite' ? '做题时点击底部「收藏」，重点题目会整理在这里' : '继续保持，练习中答错的题目会自动收录到这里'"
      action-text="去刷题"
      @action="goHome"
    />

    <template v-else-if="activeModule">
      <!-- 模块切换 -->
      <view v-if="groups.length > 1" class="tabs">
        <view
          v-for="g in groups"
          :key="g.id"
          class="tab"
          :class="{ active: g.id === activeModule.id }"
          @click="activeModuleId = g.id"
        >{{ g.name }} <text class="tab-count">{{ g.count }}</text></view>
      </view>

      <view class="card summary">
        <view>
          <view class="summary-num">{{ activeModule.count }}</view>
          <view class="muted">{{ activeModule.name }} · 共 {{ total }} 题</view>
        </view>
        <view class="summary-actions">
          <text class="link" @click="openList({ moduleId: activeModule.id }, `${activeModule.name}${label}`)">查看全部</text>
          <button class="practice-btn" @click="practice({ moduleId: activeModule.id })">
            {{ kind === 'wrong' ? '错题重练' : '开始练习' }}
          </button>
        </view>
      </view>
      <view v-if="kind === 'wrong'" class="muted hint">错题重练中连续答对达到设定次数，会自动移出错题集</view>

      <view v-for="bank in activeModule.children" :key="bank.id" class="card bank">
        <view class="bank-head">
          <view class="bank-top" @click="openList({ bankId: bank.id }, bank.name)">
            <text v-if="splitName(bank.name).tag" class="bank-tag">{{ splitName(bank.name).tag }}</text>
            <text class="bank-name">{{ splitName(bank.name).title }}</text>
            <text v-if="kind !== 'wrong'" class="bank-count">{{ bank.count }} 题</text>
            <view class="ic ic-chevron" />
          </view>
          <view v-if="kind === 'wrong'" class="bank-sub">
            <text class="bank-count" @click="openList({ bankId: bank.id }, bank.name)">共 {{ bank.count }} 题</text>
            <text class="export-btn" @click.stop="exportBank = bank">导出 Word</text>
          </view>
        </view>
        <template v-for="sec in sections(bank)" :key="sec.course?.id ?? 0">
          <view v-if="sec.course" class="course-head">
            <text class="course-name" @click="openList({ courseId: sec.course.id }, sec.course.name)">{{ sec.course.name }}</text>
            <text class="muted count">{{ sec.course.count }} 题</text>
            <text class="spacer" />
            <text class="mini-btn" @click="practice({ courseId: sec.course.id })">练习</text>
          </view>
          <view v-for="ch in sec.chapters" :key="ch.id" class="chapter" :class="{ indented: sec.course }">
            <view class="chapter-name" @click="openList({ chapterId: ch.id }, ch.name)">
              <text>{{ ch.name }}</text>
              <text class="muted count">{{ ch.count }} 题</text>
            </view>
            <text class="mini-btn" @click="practice({ chapterId: ch.id })">练习</text>
          </view>
        </template>
      </view>
    </template>
    <!-- 导出 Word 选项 -->
    <view v-if="exportBank" class="sheet-mask" @click="exportBank = null">
      <view class="sheet" @click.stop>
        <view class="sheet-title">导出 Word</view>
        <view class="muted sheet-sub">{{ exportBank.name }} · {{ exportBank.count }} 道错题</view>
        <view class="sheet-option" @click="doExport('inline')">
          <view class="option-title">答案跟在题后</view>
          <view class="muted">每道题下面直接是答案和解析，适合复习浏览</view>
        </view>
        <view class="sheet-option" @click="doExport('end')">
          <view class="option-title">答案放在文末</view>
          <view class="muted">题目在前、答案集中在最后，适合打印出来重做</view>
        </view>
        <view class="sheet-cancel" @click="exportBank = null">取消</view>
      </view>
    </view>
  </view>
</template>

<style lang="scss" scoped>
.tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 14rpx;
  padding: 20rpx 32rpx 0;
}
.tab {
  padding: 10rpx 28rpx;
  border-radius: 999rpx;
  background: $lemon-surface;
  color: $lemon-muted;
  font-size: 25rpx;
  font-weight: 500;
}
.tab.active {
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
}
.tab-count {
  font-size: 22rpx;
  opacity: 0.72;
  margin-left: 4rpx;
  font-variant-numeric: tabular-nums;
}
.summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.summary-num {
  font-size: 56rpx;
  font-weight: 600;
  line-height: 1.1;
  color: $lemon-text;
  font-variant-numeric: tabular-nums;
}
.summary-actions {
  display: flex;
  align-items: center;
  gap: 24rpx;
}
.link {
  color: $lemon-muted;
  font-size: 26rpx;
}
.practice-btn {
  margin: 0;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
  border-radius: 999rpx;
  font-size: 26rpx;
  font-weight: 500;
  padding: 0 32rpx;
  line-height: 68rpx;
}
.hint {
  padding: 4rpx 34rpx 8rpx;
  font-size: 23rpx;
  color: $lemon-muted-light;
}
.bank-head {
  padding-bottom: 20rpx;
  border-bottom: 1px solid $lemon-line;
}
.bank-top {
  display: flex;
  align-items: center;
  gap: 12rpx;
}
.bank-top:active {
  opacity: 0.72;
}
.bank-tag {
  flex-shrink: 0;
  padding: 2rpx 12rpx;
  border-radius: 8rpx;
  background: $lemon-subtle;
  color: $lemon-muted;
  font-size: 21rpx;
  font-weight: 500;
  line-height: 1.5;
}
.bank-name {
  flex: 1;
  min-width: 0;
  font-size: 30rpx;
  font-weight: 600;
  line-height: 1.4;
  color: $lemon-text;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.bank-sub {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 12rpx;
}
.bank-count {
  flex-shrink: 0;
  font-size: 23rpx;
  color: $lemon-muted-light;
  font-variant-numeric: tabular-nums;
}
.export-btn {
  font-size: 22rpx;
  color: $lemon-muted;
  border: 1px solid $lemon-line;
  border-radius: 999rpx;
  padding: 4rpx 18rpx;
  line-height: 1.5;
  flex-shrink: 0;
}
.export-btn:active {
  opacity: 0.72;
}
.course-head {
  display: flex;
  align-items: center;
  padding: 24rpx 0 8rpx;
}
.course-name {
  font-size: 26rpx;
  font-weight: 600;
  color: $lemon-muted;
}
.spacer {
  flex: 1;
}
.chapter.indented {
  padding-left: 20rpx;
}
.chapter {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20rpx;
  padding: 22rpx 0;
  border-bottom: 1px solid $lemon-line;
}
.chapter:last-child {
  border-bottom: none;
  padding-bottom: 0;
}
.chapter-name {
  flex: 1;
  min-width: 0;
  font-size: 28rpx;
  color: $lemon-text;
}
.count {
  margin-left: 10rpx;
  font-size: 23rpx;
  color: $lemon-muted-light;
  font-variant-numeric: tabular-nums;
}
.mini-btn {
  flex-shrink: 0;
  font-size: 24rpx;
  font-weight: 500;
  padding: 8rpx 26rpx;
  border-radius: 999rpx;
  background: $lemon-subtle;
  color: $lemon-text;
}
.sheet-mask {
  position: fixed;
  inset: 0;
  z-index: 100;
  background: rgba(0, 0, 0, 0.42);
  display: flex;
  align-items: flex-end;
  justify-content: center;
}
.sheet {
  width: 100%;
  max-width: 750px;
  box-sizing: border-box;
  background: $lemon-bg;
  border-radius: 36rpx 36rpx 0 0;
  padding: 36rpx 32rpx calc(32rpx + env(safe-area-inset-bottom));
}
.sheet-title {
  font-size: 32rpx;
  font-weight: 600;
  text-align: center;
  color: $lemon-text;
}
.sheet-sub {
  text-align: center;
  margin: 8rpx 0 28rpx;
  font-size: 24rpx;
  color: $lemon-muted-light;
}
.sheet-option {
  background: $lemon-surface;
  border-radius: $lemon-radius;
  padding: 28rpx 32rpx;
  margin-bottom: 20rpx;
}
.sheet-option:active {
  opacity: 0.78;
}
.option-title {
  font-size: 29rpx;
  font-weight: 600;
  color: $lemon-text;
  margin-bottom: 6rpx;
}
.sheet-cancel {
  margin-top: 8rpx;
  padding: 24rpx 0;
  text-align: center;
  color: $lemon-muted;
  font-size: 29rpx;
}
</style>
