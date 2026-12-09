# 短剧剧场频道选择列表

## 目标

用户 2026-12-09 08:07 原话：“短剧模式的剧场里面要出现选择频道的列表，而不是只要推荐的内容”。

剧场（THEATER）模式顶部出现频道选择列表，点频道切到该频道的剧；默认选中第一个频道（即现在的推荐内容）。

## 现状（改前）

- `ShortDramaActivity`：FEED（推荐，垂直 ViewPager2）/ THEATER（剧场，3 列网格）/ HISTORY（历史）三个模式共用同一份 `feed`。
- `loadSource`：`SiteApi.homeContent(site)` 返回 `result.getTypes()`（该短剧站的分类/频道），只取了 `types.get(0)`，用 `categoryContent(key, types[0].typeId, "1", ...)` 当推荐 feed；types 没有留下来。
- 剧场网格没有分页，只展示 `feed` 首屏。

## 设计选择

- **频道 = 站点的 types**。`loadSource` 里把 `homeContent` 返回的 types 留下来（`channelTypes`），不重复请求。
- **频道条复用 VodFragment 的站源分类 Tab**：直接用 `TypeAdapter` + `AdapterTypeBinding`（同一套 chip、选中态、玻璃效果），不自创样式。`TypeAdapter.addAll(Result)` 会在 result list 非空时在前面加一个“首页”项，所以传一个合成的 `Result`（types = 频道，list = 空），不带“首页”项；`addAll` 本身会默认选中第 0 项。
- **剧场用独立的 `theaterList`，推荐 `feed` 不动**。`GridAdapter` 改读 `theaterList`；初始 `theaterList = feed`（默认频道即推荐内容）。
  - 备选（否决）：直接替换 `feed`。切频道就会改掉推荐页内容，违背“推荐 FEED 页不动”。
- **点网格里的剧**：先在 `feed` 里按 vod id 找；找到了按老行为跳到该位置；没找到（其他频道的剧）才把 `theaterList` 换成 `feed` 再进播放页——否则那部剧没法播。点播后上下滑就在该频道内继续。
- **切频道**：`categoryContent(key, typeId, "1", ...)` 首屏进 `theaterList`，网格回到顶部（`post` 后 `scrollToPosition(0)`，布局后再滚）。空结果/异常时恢复上一个频道的选中态并提示 `drama_no_content`，不留空网格。
- **并发**：`channelToken` 计数，过期结果丢弃；`loadSource` 开始时 `channelToken++`，换源后在途的频道请求不会覆盖新站内容。
- **选择记忆**：会话内记住（切到推荐/历史再回剧场，频道与网格都在）；换源时重置为第一个频道。不做跨启动持久化（typeId 随站源配置变，存下来可能过期）。
- **无 types 时优雅降级**：频道条 `GONE`，网格照旧展示推荐 feed，不崩。
- **不新增 string**：失败提示复用已有的 `drama_no_content`；三个 locale 无需改动。
- **分页**：网格本来就没有分页，本次只做首屏；如需翻页，后续给网格加滚动到底加载（`categoryContent` 支持 page 参数与 `getPageCount()`）。

## 改动

- `app/src/mobile/java/com/github/aiyingshi/osc/tv/ui/activity/ShortDramaActivity.java`：频道条接入、theaterList、loadChannel、GridAdapter 改读 theaterList、setMode 改切 theaterBox。
- `app/src/mobile/res/layout/activity_short_drama.xml`：网格包进 `theaterBox`（LinearLayout），顶部加横向 `channelBar`（RecyclerView，`scrollbars="none"`）。

## 验收标准

- 剧场顶部出现频道列表，样式与首页站源分类 Tab 一致（选中态/玻璃）。
- 点频道切到该频道首屏剧；默认选中第一个频道，内容即推荐内容。
- 切到推荐/历史再回剧场，频道选择与网格内容保持。
- 点网格里的剧正常进播放页；其他频道的剧点后上下滑在该频道内继续。
- 推荐页内容、历史页、换源按钮、两级滑动（点一下换集）都不变。
- 当前站没有 types 时剧场只有网格，不崩。
- 频道加载失败时选中态回到上一个频道，不留空网格。

## 验证

- GitHub beta 构建全绿，release 22 个资产（待用户真机验上述验收项）。

## 2026-12-09 黑屏修复

用户 2026-12-09 08:53 截图（`workspace/user/files/1000307973_3_o5i5.jpg`）：剧场顶部频道条已出（男频 / 女频 / 都市 / 玄幻 / 年代……），下面网格全黑、一部剧都没有，频道条里也看不出哪个频道被选中。用户 08:55 先说“撤回这个相关代码”，随即纠正“不是，剧场的还要”——频道列表保留、接着修黑屏。08:59 用户另定撤回玻璃全套（与本次无关，另一路并行做）。

### 根因（按代码链逐一核实）

链路是 `setMode(THEATER) → 频道选中态 → theaterList 填充 → 网格渲染`：

- **渲染/遮挡层面已排除**：布局是 FrameLayout 根 + `theaterBox`（LinearLayout，match_parent）内含横向 `channelBar`（wrap_content）+ 网格（0dp + weight 1）。频道条能正常显示，证明容器布局没问题；网格项是固定 160dp 海报 + 白色剧名，有数据就一定看得见。`state` 提示 TextView 在布局里排在 `theaterBox` 之后（FrameLayout 后画的在上层），干净的空加载一定会显示“这个源暂时没有短剧”——截图里没有这行字，说明当时 `feed` 非空。
- **默认频道初始加载在 v123 里只靠 loadSource 回包**：回包把 `loaded` 同时写进 `feed` 和 `theaterList`，再 `refreshChannels()`。正常单次加载这条路是对的。
- **真正的洞是 loadSource 回包没有 load token 守卫**：回包里 `theaterList.clear()` 再 `addAll(loaded)`，但 `feed` 只在 loadSource 开始时 clear、回包里不清。两次源加载重叠时（换源/点状态重载时前一次还在途），旧回包会先清掉 `theaterList`、再填空结果，而 `feed` 还留着上一次的内容——于是 `feed.isEmpty()` 为假、不显示“暂无内容”，网格却是空的；同时 `refreshChannels` 只依赖 `addAll` 的隐式首项选中，没有显式落定选中态。`loadChannel` 的回包有 token 守卫（`token != channelToken` 丢弃），`loadSource` 的回包没有，同一计数器两处标准不一。

### 修法（与恢复频道列表合在一笔提交）

- `loadSource` 开始时记 `int loadToken = ++channelToken`，回包先判 `loadToken != channelToken` 就丢弃（过期的回包不再碰 `theaterList`/`feed`）；`defaultChannelTried` 随换源重置。
- 新增 `syncTheaterGrid()`，`setMode(THEATER)` 时调用：`theaterList` 空而 `feed` 有内容就把推荐内容补回默认频道；都没内容、又没加载在途（progress 不可见）就拉一次默认频道（`loadChannel(0, ...)`，每次换源最多一次，失败保留旧内容并提示，不重复打扰）；仍空才显示“这个源暂时没有短剧”。剧场不再无声黑屏。
- `refreshChannels()` 在 `addAll` 之后显式 `channelAdapter.setSelected(0)`，选中态落定并重绑芯片，不只依赖 `addAll` 的隐式选中。
- `loadChannel` 成功后 `showState(null, false)`，防止旧的“暂无内容”盖在已填满的网格上。
- 不动：推荐 FEED、历史、换源、两级滑动（点一下换集）、玻璃相关。

### 回滚与恢复小史

- v123（1d10bab79）上线频道列表；用户报黑屏后 2ab034823 曾整段撤回（构建已由主 agent 取消，未发版）；本次任务以 `git revert 2ab034823` 恢复频道列表，再叠加上述黑屏修复，合为一笔原子提交。
- 新增验收：进剧场立刻有默认频道内容、首频道高亮；重叠加载不再留空网格；无内容时显示“这个源暂时没有短剧”而不是黑屏；切频道失败保留旧内容并提示。

## 频道条顶到状态栏（2026-12-09）

### 现象

v125 截图：剧场内容正常、男频蓝色选中态正常，但频道条贴着屏幕最顶边，几乎没有上边距，用户说点不到它。

### 根因

- 手机主题（`app/src/mobile/res/values/styles.xml`）状态栏透明（`statusBarColor` transparent、`windowDrawsSystemBarBackgrounds` true），页面是 edge-to-edge。
- `ShortDramaActivity` 全页没有任何 WindowInsets 处理，布局根 `FrameLayout` 也没有 `fitsSystemWindows`；`theaterBox` 从 y=0 开始，`channelBar` 只有 6dp 上边距，频道 chip 的上半截伸进状态栏区域——那块区域的触摸归系统，点不到。
- 推荐 FEED 是全屏视频页、历史是可滚动列表，顶到状态栏不影响使用，所以只有剧场频道条中招。

### 修法

- 新增 `ShortDramaActivity.applyChannelBarInsets()`，在 `initView()` 里频道条配好后调用，按项目已有写法（`AudioActivity.applyAudioInsets()`）：先记下频道条原有四边 padding，`ViewCompat.setOnApplyWindowInsetsListener` 在根布局上读 `statusBars() | displayCutout()` 的 top inset，加到频道条上边距上（6dp + 状态栏高度），其余三边不动；监听返回 insets 不消费；再 `requestApplyInsets` + post 一次重发。
- 只动频道条的上边距；频道样式、网格、底栏、频道切源逻辑（loadSource token 守卫、syncTheaterGrid）、玻璃相关一字未动。
- 验收：频道条完整落在状态栏下面，一排频道都能点到并切内容。

## 回滚

Revert 本提交即可。行为回退到：剧场只有推荐网格，无频道条。

## Recovery anchor

- 目标：剧场加频道选择列表（见上）+ 修 2026-12-09 黑屏（见“黑屏修复”一节）。
- 分支/HEAD：main，基线 80c5b22a0（玻璃全套已撤回）；本次在 2ab034823 的撤回之上恢复频道列表并叠加黑屏修复，合一笔提交。
- 已完成：恢复 + 黑屏修复代码 + 本文档；待：提交、推送（不触发构建，由主 agent 在玻璃撤回落地后统一触发一次合并构建）、上报。
- 未验证：真机验收（进剧场立刻有内容、首频道高亮、重叠加载、空源提示、频道切换、网格点播）。
- 下一步：task_guard finish 提交并打 recovery tag，推 main，不触发构建，上报提交号与根因/修法/测试点。
