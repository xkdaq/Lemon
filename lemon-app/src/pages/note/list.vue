<script setup lang="ts">
import { computed, ref } from 'vue'
import { onLoad, onReachBottom, onUnload } from '@dcloudio/uni-app'
import { NOTE_SAVED, listNoteBanks, listNotes, type NoteBank, type NoteItem, type NoteSavedEvent } from '@/api/note'
import { assetUrl } from '@/utils/html'
import { usePageTheme } from '@/utils/settings'
import EmptyState from '@/components/EmptyState.vue'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/**
 * 我的笔记：
 * - 从「我的」进来：按题库归类（模块 → 题库，显示笔记数），点题库看这个题库的笔记；只有一个题库时直接列出笔记
 * - ?bankId=&title=：这个题库的笔记；?all=1：全部笔记。都是最近修改的在前
 */
const bankId = ref<number>()
const showAll = ref(false)
const banks = ref<NoteBank[]>([])
const banksLoaded = ref(false)

/** 列笔记还是列题库 */
const listMode = computed(() => bankId.value != null || showAll.value || (banksLoaded.value && banks.value.length <= 1))

const list = ref<NoteItem[]>([])
const total = ref(0)
const loading = ref(false)
const loaded = ref(false)
let pageNum = 0

async function loadMore(reset = false) {
  if (loading.value) return
  if (reset) {
    pageNum = 0
  } else if (loaded.value && list.value.length >= total.value) {
    return
  }
  loading.value = true
  try {
    const r = await listNotes(pageNum + 1, 20, bankId.value)
    pageNum++
    list.value = reset ? r.list : list.value.concat(r.list)
    total.value = r.total
    loaded.value = true
  } finally {
    loading.value = false
  }
}

async function refresh() {
  if (bankId.value == null && !showAll.value) {
    banks.value = await listNoteBanks()
    banksLoaded.value = true
  }
  if (listMode.value) await loadMore(true)
}

/** 按模块分段；只有一个模块时不显示模块名 */
const sections = computed(() => {
  const map = new Map<number, { moduleId: number; moduleName: string; banks: NoteBank[] }>()
  for (const b of banks.value) {
    const sec = map.get(b.moduleId) ?? { moduleId: b.moduleId, moduleName: b.moduleName || '其他', banks: [] }
    sec.banks.push(b)
    map.set(b.moduleId, sec)
  }
  return [...map.values()]
})
const noteTotal = computed(() => banks.value.reduce((sum, b) => sum + b.count, 0))

/** 把题库名开头的【27版】拆成前置小标（和错题集、收藏集一致） */
function splitName(name: string | null): { tag: string; title: string } {
  if (!name) return { tag: '', title: '已删除的题库' }
  const m = /^【([^】]{1,8})】\s*(.+)$/.exec(name)
  return m ? { tag: m[1], title: m[2] } : { tag: '', title: name }
}

// 详情页里改了 / 删了笔记：刷新
const onSaved = (_: NoteSavedEvent) => refresh()

onLoad((q) => {
  if (q?.bankId) {
    bankId.value = Number(q.bankId)
    uni.setNavigationBarTitle({ title: q.title ? decodeURIComponent(q.title) : '笔记' })
  } else if (q?.all) {
    showAll.value = true
    uni.setNavigationBarTitle({ title: '全部笔记' })
  }
  uni.$on(NOTE_SAVED, onSaved)
  refresh()
})
onUnload(() => uni.$off(NOTE_SAVED, onSaved))
onReachBottom(() => {
  if (listMode.value) loadMore()
})

function open(n: NoteItem) {
  uni.navigateTo({ url: `/pages/note/detail?questionId=${n.questionId}` })
}
function openBank(b: NoteBank) {
  const title = encodeURIComponent(b.bankName || '已删除的题库')
  uni.navigateTo({ url: `/pages/note/list?bankId=${b.bankId}&title=${title}` })
}
const openAll = () => uni.navigateTo({ url: '/pages/note/list?all=1' })
const goHome = () => uni.switchTab({ url: '/pages/index/index' })
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <!-- 按题库归类 -->
    <template v-if="!listMode">
      <view class="card summary" @click="openAll">
        <view>
          <view class="summary-num">{{ noteTotal }}</view>
          <view class="muted">条笔记 · {{ banks.length }} 个题库</view>
        </view>
        <view class="summary-link">
          <text>查看全部</text>
          <view class="ic ic-chevron" />
        </view>
      </view>
      <template v-for="sec in sections" :key="sec.moduleId">
        <view v-if="sections.length > 1" class="sec-title">{{ sec.moduleName }}</view>
        <view class="card bank-card">
          <view v-for="b in sec.banks" :key="b.bankId" class="bank-row" @click="openBank(b)">
            <view class="bank-main">
              <view class="bank-top">
                <text v-if="splitName(b.bankName).tag" class="bank-tag">{{ splitName(b.bankName).tag }}</text>
                <text class="bank-name">{{ splitName(b.bankName).title }}</text>
              </view>
              <view class="bank-sub muted">最近 {{ b.updatedAt }}</view>
            </view>
            <text class="bank-count">{{ b.count }} 条</text>
            <view class="ic ic-chevron" />
          </view>
        </view>
      </template>
    </template>

    <!-- 笔记列表 -->
    <template v-else>
      <view v-for="n in list" :key="n.questionId" class="card item" @click="open(n)">
        <view class="stem muted">{{ n.stemText }}</view>
        <view v-if="n.content" class="content">{{ n.content }}</view>
        <view v-if="n.images.length" class="imgs">
          <image v-for="u in n.images.slice(0, 3)" :key="u" class="img" :src="assetUrl(u)" mode="aspectFill" />
          <text v-if="n.images.length > 3" class="more muted">+{{ n.images.length - 3 }}</text>
        </view>
        <view class="foot muted">
          <!-- 题库里已经知道是哪个题库，只显示章节 -->
          <text class="where">{{ (bankId != null ? [n.chapterName] : [n.bankName, n.chapterName]).filter(Boolean).join(' · ') }}</text>
          <text>{{ n.updatedAt }}</text>
        </view>
      </view>
      <EmptyState
        v-if="loaded && !list.length"
        icon="note"
        :title="bankId != null ? '这个题库没有笔记了' : '还没有笔记'"
        desc="做题查看解析时可以随时记笔记，支持文字与图片"
        action-text="去刷题"
        @action="goHome"
      />
    </template>
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding-bottom: 48rpx;
}

/* 按题库归类 */
.summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.summary:active {
  opacity: 0.72;
}
.summary-num {
  font-size: 56rpx;
  font-weight: 600;
  line-height: 1.1;
  color: $lemon-text;
  font-variant-numeric: tabular-nums;
}
.summary-link {
  display: flex;
  align-items: center;
  gap: 6rpx;
  font-size: 26rpx;
  color: $lemon-muted;
}
.sec-title {
  padding: 16rpx 40rpx 0;
  font-size: 24rpx;
  font-weight: 500;
  color: $lemon-muted;
}
.bank-card {
  padding-top: 4rpx;
  padding-bottom: 4rpx;
}
.bank-row {
  display: flex;
  align-items: center;
  gap: 14rpx;
  padding: 24rpx 0;
}
.bank-row + .bank-row {
  border-top: 1px solid $lemon-line;
}
.bank-row:active {
  opacity: 0.72;
}
.bank-main {
  flex: 1;
  min-width: 0;
}
.bank-top {
  display: flex;
  align-items: center;
  gap: 12rpx;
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
  font-size: 29rpx;
  font-weight: 600;
  line-height: 1.4;
  color: $lemon-text;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.bank-sub {
  margin-top: 6rpx;
  font-size: 22rpx;
}
.bank-count {
  flex-shrink: 0;
  font-size: 24rpx;
  color: $lemon-muted;
  font-variant-numeric: tabular-nums;
}

/* 笔记列表 */
.stem {
  font-size: 24rpx;
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.content {
  margin-top: 12rpx;
  font-size: 28rpx;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-all;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.imgs {
  display: flex;
  align-items: center;
  gap: 12rpx;
  margin-top: 12rpx;
}
.img {
  width: 140rpx;
  height: 140rpx;
  border-radius: 10rpx;
}
.more {
  font-size: 24rpx;
}
.foot {
  display: flex;
  gap: 16rpx;
  margin-top: 12rpx;
  font-size: 22rpx;
}
.where {
  flex: 1;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}
</style>
