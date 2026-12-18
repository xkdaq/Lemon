// 小程序自定义底部标签栏（说明见 src/utils/tabBar.ts）。
// 顺序和 pages.json 的 tabBar.list 一致；「背诵」在后台「小程序管理」关掉、或这个小程序没有能看的背诵资料时隐藏。
var ALL = [
  { path: 'pages/index/index', text: '首页', icon: 'home' },
  { path: 'pages/recite/index', text: '背诵', icon: 'recite' },
  { path: 'pages/mine/index', text: '我的', icon: 'mine' },
]
var STYLE_KEY = 'lemon_tabbar'
var FEATURES_KEY = 'lemon_mp_features'
// 和 theme.json / utils/theme.ts 默认配色 paper 一致；用户端写入存储前先用它
var LIGHT = { color: '#969b96', selectedColor: '#181a18', bg: '#ffffff', border: '#eaece9', dark: false }
var DARK = { color: '#646964', selectedColor: '#eceeeb', bg: '#161816', border: '#272a27', dark: true }

function read(key) {
  try {
    return wx.getStorageSync(key) || null
  } catch (e) {
    return null
  }
}

function systemDark() {
  try {
    var info = wx.getAppBaseInfo ? wx.getAppBaseInfo() : wx.getSystemInfoSync()
    return info.theme === 'dark'
  } catch (e) {
    return false
  }
}

Component({
  data: {
    items: [],
    selected: '',
    style: LIGHT,
  },
  lifetimes: {
    attached: function () {
      this.refresh()
    },
  },
  pageLifetimes: {
    show: function () {
      this.refresh()
    },
  },
  methods: {
    refresh: function () {
      var pages = getCurrentPages()
      var route = pages.length ? pages[pages.length - 1].route : ''
      var features = read(FEATURES_KEY) || {}
      var style = read(STYLE_KEY) || (systemDark() ? DARK : LIGHT)
      var suffix = style.dark ? '-dark' : ''
      var items = ALL.filter(function (t) {
        return t.icon !== 'recite' || features.recite !== false
      }).map(function (t) {
        return {
          path: t.path,
          text: t.text,
          icon: '/static/tabbar/' + t.icon + suffix + '.png',
          activeIcon: '/static/tabbar/' + t.icon + '-active' + suffix + '.png',
        }
      })
      this.setData({ items: items, selected: route, style: style })
    },
    go: function (e) {
      var path = e.currentTarget.dataset.path
      if (path === this.data.selected) return
      wx.switchTab({ url: '/' + path })
    },
  },
})
