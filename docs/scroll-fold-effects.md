# 全部主页面滑动/折叠效果

## 目标

用户 2026-12-09 23:17 定：音乐 App 录屏里的滑动/折叠效果，全部主页面都做。
参考录屏：`~/workspace/user/media_library/video/fd/fdd1df74e51c2cb0512a39040785c3c92796a521b5ce5d26fa9159fc55ceeafe.mp4`
（15 秒，一个音乐 App；逐帧核实出下面三处效果）。

## 参考里的三处效果

1. **大标题折叠**：页面顶部大标题（“在线音乐”“设置”那种），往下滑缩成小标题；
   滚远了右上角出“回到顶部”小按钮，点它回顶部。
2. **底部折叠隐藏**：往下滑时底部导航胶囊整个滑走，只剩右下角小圆按钮；往上滑就滑回来。
3. **底部标签切换横向滑动过场**：切 tab 时页面横向滑入。
4. **不做**：参考顶部那行当前歌曲跑马灯——音乐 App 特有的，视频 App 没有对应物。

## 硬约束

只动位移/透明度/可见性。玻璃全套（v119–v124）因逐帧位图捕获太卡，已于
2026-12-09 撤回（80c5b22a0），绝不能把卡顿带回来：不做逐帧位图捕获、不新增
玻璃捕获。底栏仍是现有的 FloatingNavBar/GlassNavBar（Compose 玻璃胶囊），
只给它加显隐动画，别重做；`liquid_glass` 开关行为不变，底栏 6 项不变。

## 每页的落法（逐页判断）

| 页面 | 大标题折叠 | 底栏下滑隐藏 | 回到顶部 | 标签切换滑动 | 说明 |
|---|---|---|---|---|---|
| 首页 VodFragment | 已有（AppBar 滚动收起，分类栏吸顶） | 已有（`HomeActivity.onContentScrolled`） | 已有（右下角 top FAB） | 新增（容器横向滑入） | 首页三处本来就有，只补第 3 处 |
| 设置主页面 SettingFragment | 新增（30sp 大标题随内容滚走，顶部小标题淡入） | 新增（滚动转发给 HomeActivity） | 新增（右上角“回到顶部”小按钮，滚过 300dp 出现） | 新增（同上） | 标题行移入 NestedScrollView 内容里；小标题条用 `?attr/colorSurface` 底 |
| 设置子页（增强/播放/弹幕/字幕/AI/去广告/详情/账号/个人/TMDB/搜索） | 不做（标准小标题工具栏，本来就没有大标题） | 不做（本次不动；切页时 `HomeActivity.change()` 会把底栏恢复显示） | 不做（同上） | 新增（同上，容器级动画覆盖全部 fragment 切换） | 子页不是主页面；10 个子页各改布局+代码动静太大，收益低 |
| 追更/我的页 ProfileActivity | 新增（22sp“我的”页头随内容滚走，Activity 工具栏标题“我的”留在顶部当小标题） | 不适用（独立 Activity，没有 HomeActivity 的底栏） | 新增（右上角“回到顶部”小按钮） | 不适用（不是 tab 宿主） | 页头移入 ScrollView 内容里 |
| 实验室/本地源 LabActivity | 不做（标准工具栏标题，无大标题；开发者工具页） | 不适用（独立 Activity，无底栏） | 不做 | 不适用 | 工具页不套这套效果 |
| 短剧 ShortDramaActivity | 不做（全屏视频上下滑的沉浸页，无页面标题） | 不做（底栏是它自己的剧场导航 推荐/剧场/历史/首页，不是 HomeActivity 底栏） | 不做 | 不做（模式切换是换内容，不是 tab 切页） | 沉浸页不硬套 |
| 详情页 VideoActivity / TmdbDetailActivity | 不做（播放器页，无大标题；播放器控制条已有自己的显隐） | 不适用（无底栏） | 不做 | 不适用 | 播放器页不动 |
| 直播 LiveActivity | 不做（全屏播放器） | 不适用 | 不做 | 不适用 | 同上 |

## 实现

- `ui/custom/ScrollFoldHelper.java`（新增）：轻量共用件。一个滚动视图只能挂一个
  `OnScrollChangeListener`（后挂的会顶掉先挂的），所以折叠、回顶、底栏转发走
  同一个 `bind()` 调用。`bind()` 里只做：转发 dy 给 `HomeActivity.onContentScrolled`
 （仅当前可见页）、按 300dp 阈值开关回顶按钮（点它 `smoothScrollTo(0, 0)`）、
  按折叠距离算进度回调。回顶按钮文案 `@string/back_to_top`（三语言都加了）。
- `SettingFragment`：`fragment_setting.xml` 根改 FrameLayout；标题行移入
  NestedScrollView 内容首位（初始外观不变）；顶部叠一个 56dp 小标题条
  `#compactBar`（`?attr/colorSurface` 底，小标题+搜索，初始 invisible，按折叠
  进度改 alpha）；右上角 `#backTopBtn` 小按钮。折叠距离用标题行实测高度
  （`titleRow.post` 量，量好前 helper 用 72dp 兜底）。
- `ProfileFragment`：`fragment_profile.xml` 根改 FrameLayout；页头移入 ScrollView
  内容首位；右上角 `#backTopBtn` 小按钮。
- `HomeActivity.changeFragment()`：切页时容器横向滑入——新页从滑动方向
  32dp 外滑回 0，同时 alpha 0.4→1，200ms，`DecelerateInterpolator`。
  只在实际切页且 activity 已 resumed 时做（初始加载与旋转恢复不做动画）；
  快速连点先 `cancel()` 再起新的，不攒状态。

## 验证（真机）

- 设置页：下滑大标题滚走、小标题淡入；滚远右上角出“回到顶部”，点它回顶；
  下滑底栏收起、上滑底栏回来；切首页/设置有横向滑动。
- 我的页：下滑“我的”页头滚走，工具栏标题留在顶部；滚远出“回到顶部”。
- 首页：分类栏照常吸顶、top FAB 照常、底栏照常收起/出现；切 tab 横向滑入。
- 卡不卡：滚动过程只动位移/透明度，设置页滑动应与撤回玻璃全套后的 v125/v126
  同样流畅；出现卡顿先看是不是别的回归。

## 回滚

整笔提交 revert 即可（布局改动随提交一起回退；字符串 `back_to_top` 留在
strings 里无害，下次用到再说）。
