<script setup lang="ts">
import { ref } from 'vue'
import { onLoad, onPullDownRefresh } from '@dcloudio/uni-app'
import { clearReciteCache, listReciteBooks, type ReciteBook } from '@/api/recite'
import { usePageTheme } from '@/utils/settings'
import EmptyState from '@/components/EmptyState.vue'

/** 小程序：页面配色（深浅色 / 后台配色），见 utils/settings.ts */
const themeStyle = usePageTheme()

/** 背诵 tab：A-1 胶囊直达结构（上方主入口“按套背”，下方三列细线快捷入口） */
const books = ref<ReciteBook[]>([])
const loaded = ref(false)

async function load() {
  try {
    books.value = await listReciteBooks()
  } finally {
    loaded.value = true
  }
}

onLoad(load)
onPullDownRefresh(async () => {
  clearReciteCache()
  await load().finally(() => uni.stopPullDownRefresh())
})

const SUB_ENTRIES = [
  { page: 'points', title: '考点' },
  { page: 'dist', title: '辨析' },
  { page: 'traps', title: '错误说法' },
]

function open(b: ReciteBook, page: string) {
  uni.navigateTo({ url: `/pages/recite/${page}?bookId=${b.id}` })
}
</script>

<template>
  <!-- #ifdef MP-WEIXIN -->
  <page-meta :page-style="themeStyle" />
  <!-- #endif -->
  <view class="page">
    <view v-for="(b, idx) in books" :key="b.id" class="card book">
      <!-- 主入口：书名 + 题量 + 深墨胶囊「按套背」 -->
      <view class="book-main" @click="open(b, 'seq')">
        <view class="book-info">
          <view class="book-title-row">
            <view class="book-dot" :class="{ active: idx === 0 }" />
            <view class="book-name">{{ b.name }}</view>
          </view>
          <view class="book-meta">{{ b.sets.length }} 套 · {{ b.itemCount }} 题</view>
        </view>
        <view class="seq-pill">按套背</view>
      </view>

      <!-- 次入口：极简三等分细线栏 -->
      <view class="sub-grid">
        <view
          v-for="e in SUB_ENTRIES"
          :key="e.page"
          class="sub-cell"
          @click="open(b, e.page)"
        >
          {{ e.title }}
        </view>
      </view>
    </view>

    <view v-if="books.length" class="footnote">免费开放 · 涵盖高频考点与典型干扰项</view>
    <EmptyState v-if="loaded && !books.length" icon="book" title="暂时还没有背诵资料" desc="考前核心背诵资料上线后会在这里免费开放" />
  </view>
</template>

<style lang="scss" scoped>
.page {
  padding: 24rpx 0 48rpx;
}

.book {
  padding: 0;
  margin: 0 32rpx 24rpx;
  overflow: hidden;
}

.book-main {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24rpx;
  padding: 32rpx;
}
.book-main:active {
  opacity: 0.78;
}

.book-info {
  flex: 1;
  min-width: 0;
}

.book-title-row {
  display: flex;
  align-items: center;
  gap: 14rpx;
}

.book-dot {
  width: 12rpx;
  height: 12rpx;
  border-radius: 50%;
  background: $lemon-muted-light;
  flex-shrink: 0;
}
.book-dot.active {
  background: $lemon-spark;
}

.book-name {
  font-size: 32rpx;
  font-weight: 600;
  color: $lemon-text;
  line-height: 1.35;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.book-meta {
  margin-top: 8rpx;
  padding-left: 26rpx;
  font-size: 24rpx;
  color: $lemon-muted-light;
  font-variant-numeric: tabular-nums;
}

.seq-pill {
  flex-shrink: 0;
  padding: 14rpx 32rpx;
  border-radius: 999rpx;
  background: $lemon-btn-bg;
  color: $lemon-btn-fg;
  font-size: 26rpx;
  font-weight: 500;
  line-height: 1.4;
}

.sub-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  border-top: 1px solid $lemon-line;
}

.sub-cell {
  padding: 24rpx 0;
  text-align: center;
  font-size: 26rpx;
  font-weight: 500;
  color: $lemon-muted;
  border-right: 1px solid $lemon-line;
}
.sub-cell:last-child {
  border-right: none;
}
.sub-cell:active {
  background: $lemon-subtle;
}

.footnote {
  text-align: center;
  font-size: 23rpx;
  color: $lemon-muted-light;
  padding-top: 12rpx;
}

.empty {
  padding: 120rpx 0;
  text-align: center;
}
</style>
