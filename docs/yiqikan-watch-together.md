# 一起看（Watch Together）

用户 2026-12-18 拍板做完整版。设计依据：星辰 1.4.1「一起看」源码提取包的协议说明（分析报告在工作区 yiqikan-extract/ANALYSIS.md），照协议重写，不搬混淆代码，不与星辰互通。

## 完成句

增强设置「一起看」开关（默认关）打开后，播放页操作行出现「一起看」入口，可建房（6 位房号、可设密码）或填房号进房；房主播放/暂停/拖动/切集同步给客人，房间可聊天、聊天飘弹幕、成员在线列表；断线自动重连（公共 broker 顺序重试）；TV 端增强设置可进房当客人屏；房号可复制/分享。编测试版交付，真机双机验证待用户。

## 设计要点

- 零新依赖：OkHttp WebSocket + 手写 MQTT 3.1.1 报文（CONNECT 带遗嘱、SUBSCRIBE、PUBLISH QoS1/retain、PINGREQ）。
- Broker：wss://broker.hivemq.com:8884/mqtt、wss://test.mosquitto.org:8081/mqtt 顺序重试（去掉星辰自建 relay）。主题前缀 `ay/room/{房号}/`（msg 广播、state 房主状态 retain、p/{clientId} 在线状态 retain）。
- 同步：房主每 3 秒广播 sync（url/pos/playing/ts/集信息），暂停/拖动/切集立即单发；客人位置差超 1500ms 才校正，客人进度条只读。
- 房间页独立 Activity（main 包双端共享，照 LabActivity 模式），EXO 内核，PlaySpec 思路喂 URL+headers（DefaultHttpDataSource 带请求头）。房主切集用 SiteApi.playerContent 同步解析（后台线程）。
- 密码仅客户端比对（明文在 state 里），界面明示局限；房间内容对知道房号的人可见，入口弹窗明示。
- 本地/内网地址建房时提示客人多半播不了；客人起播失败给明确提示+重试，不黑屏。
- 明确不做：语音合唱/K歌联机（依赖对方 voice.dex）、与星辰互通、底栏加项、自建 broker。

## 入口

- 开关：设置 → 增强功能 → 一起看行（手机/TV 都有，默认关，关时入口不出现）。
- 手机：播放页（详情页）操作行「一起看」按钮（投屏旁）→ 弹窗填昵称、建房/进房。
- TV：增强功能一起看行，关时点击开启，开时点击进房（填房号），长按开关。

## 未验证（交付时明示）

- 公共 broker 国内网络可达性/延迟/限流：最大未知，必须真机双机（最好不同网络）实测。
- 客人同 URL 播放成功率取决于源（IP 绑定/防盗链/直链时效）。
- 同步手感参数（3 秒/1500ms）照星辰，未在咱们播放链路调过。

## Recovery anchor

- 目标/验收：见完成句；GitHub 构建绿、release 22 资产、四 APK 链接交付、版本记录第 145 条。
- 状态：实施中（2026-12-18 晚开工，基线 main 92ff7afed 第 144 版）。
- 下一步：写 watch 包代码与钩子，push 自动构建。
