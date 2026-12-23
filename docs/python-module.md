# Python 可选模块（python-module）

> 用户 2026-12-20 拍板「把Python拆成可选模块」：第 147 版同步上游 Python 运行时扩展
> （Chaquopy 17.2.0、numpy/cryptography/pywasm 等）后，手机 arm64 包 78MB → 99.2MB。
> 本任务把整个 Python 运行时拆为第七个可选模块，基础包瘦回去。

## Recovery anchor

- **目标**：基础包不带 Chaquopy 原生库与 `assets/chaquopy/**`；模块页下载 Python 模块后
  `.py` 站源/本地源 `.py`/Python 字幕脚本正常工作；未装时明确提示「请到模块里面下载 Python」，
  不静默失败。
- **现状实测（v147 APK，mobile-arm64，99,190,984 字节）**：Python 占约 34.4MB（Stored 口径）：
  原生库 9 个约 10.4MB（libcrypto_python 4.54MB、libpython3.10 3.49MB、libsqlite3_python
  1.22MB、libssl_python 0.96MB、libchaquopy_java 0.15MB、4 个 3.7KB 转发 stub）；
  `assets/chaquopy/` 约 24.1MB（requirements-common.imy 17.97MB、stdlib-common.imy 3.14MB、
  stdlib-<abi>.imy 1.50MB、bootstrap-native 约 1.70MB、bootstrap.imy 0.44MB、cacert.pem、
  app.imy、build.json、requirements-<abi>.imy）。
- **验收**：CI 绿；release 资产含 `module-python-<abi>-560.zip` 且总包含 7 个分包；
  下载 APK 核对无 `assets/chaquopy/*.imy` 与 Python 原生库、包体实测下降；
  真机：未装模块开 .py 源得明确提示；装模块后 .py 源/本地源 .py 正常（待用户验证）。

## 设计

Chaquopy 官方不支持运行时下载解释器（assets 必须随 APK），但咱们已有自研
`chaquo/.../Platform.java`（fork 自 AndroidPlatform），拆分收在三处：

1. **构建（app/build.gradle）**：
   - `packaging.jniLibs.excludes` 加 9 个 Python 原生库（×2 ABI），与现有 6 模块同法。
   - `androidResources.ignoreAssetsPatterns` = AGP 默认表 + `!chaquopy`，把
     `assets/chaquopy/` 整目录排除出 APK（aapt --ignore-assets 按目录名匹配）。
   - `packageModules*` 增加 python 分包：原生库从 merged native libs 产物里按
     文件名+ABI 目录搜索（同 DV 渲染器的布局无关搜索，排除 stripped）；
     chaquopy assets 从 merged assets 产物里找 `chaquopy/build.json` 所在目录，
     打成内层 `chaquopy-assets.zip`（条目为 `assets/chaquopy/<相对路径>`）。
     分包文件 = 9 个 .so + `chaquopy-assets.zip`，manifest/sha256/总包机制不变。
2. **运行时（chaquo Platform.java）**：按模块目录约定 `getDir("modules")/python/`
   （与 app 侧 ModuleManager 同约定，chaquo 不反向依赖 app）：
   - 若 `chaquopy-assets.zip` 存在，先 `AssetManager.addAssetPath(该 zip)`，
     再读 build.json / 提取 bootstrap 等 assets——`java.android.initialize`
     内部的 AssetFinder 走同一个 AssetManager，app/requirements/stdlib-<abi>
     三个 .imy 因此能从模块 zip 读到。
   - 原生库：模块目录有 .so 时按依赖顺序 `System.load(绝对路径)`
     （crypto_python → ssl_python → sqlite3_python → python3.10 →
     chaquopy_java → 三个 *_chaquopy stub → python3；DT_NEEDED 已 readelf 核对），
     否则回退 `System.loadLibrary`（debug/过渡期包内仍有库时走老路）。
3. **未装提示（app 侧）**：`ModuleManager.requireInstalled` 在三个 Python 入口构造前
   把关——`PyLoader`（.py 站源/本地源）、`PythonSubtitleScriptRuntime`（字幕脚本）、
   `VodResolveService`（隔离进程预载）。未装或开关关时抛专用异常
   `ModuleNotInstalledException`（文案「Python 模块未安装，请到 设置 → 模块 下载 Python」）；
   模块入口：设置 → 模块 → Python 行在线下载/本地导入。
   - 第 148 版真机实证：抛裸 `IllegalStateException` 时，SiteViewModel 三处与
     LiveViewModel 两处错误处理只放行 ExtractException、其余吞成空白页，用户开
     .py 源只看到一片空白（2026-12-21 用户确认）。第 149 版起错误处理用
     `ModuleNotInstalledException.find()`（沿 cause 链）识别并原样浮提示：
     首页/分类/详情/单站搜索/播放走 Result.error 文案，聚合搜索每轮 Notify 一次，
     直播解析/取址同理；字幕脚本工厂改懒构造、install 不包装该异常。
     以后新增模块把关入口必须抛这个类型，别退回裸异常。

## 同步上游注意事项

- `chaquo/src/main/java/.../Platform.java`、`chaquo/build.gradle`、
  `chaquo/requirements.txt` 是上游文件：上游改 Python 运行时（版本、requirements、
  wheelhouse、Platform 逻辑）时，合并后必须复核本文件的三处拆分点：
  build.gradle 的 excludes/ignoreAssetsPatterns/packageModules python 分支、
  Platform 的 addAssetPath 与 System.load 分支、ModuleDefinition.PYTHON 的文件清单
  （Python 版本变了 libpython3.10.so 文件名会变，清单与 loadOrder 要同步改）。
- requirements 增删包只影响 requirements-common.imy 大小，不影响拆分结构。
- 若上游把 Platform 改回官方 AndroidPlatform，本拆分失效，须重新评估。

## 第 151 版真机根因：libpython3.10.so 无 SONAME（2026-12-21）

用户装好模块开 .py 源：一个源弹了脚本 Toast 后首页空白，另一个源明确报
`UnsatisfiedLinkError: dlopen failed: library "libpython3.10.so" not found:
needed by .../app_modules/python/libchaquopy_java.so`。

根因：9 个 Chaquopy 原生库里只有 `libpython3.10.so` 没有 SONAME（readelf 实测，
其余 8 个都有）。在 APK 里时 nativeLibraryDir 在 linker namespace 搜索路径中，
DT_NEEDED 按文件名解析；拆到模块目录后按全路径 `System.load` 预载，无 SONAME
的库不按名字登记，依赖方（libchaquopy_java.so、libpython3.so 及 bootstrap-native
扩展）按 `libpython3.10.so` 找不到。收割与加载顺序都没问题，zip 里 9 库齐全。

修复（第 152 版）：`packageModules` 打包时用 patchelf 0.18.0（固定版本+SHA-256
下载，PATH 有则用现成的）给收割副本 `--set-soname libpython3.10.so` 并
`--print-soname` 校验，manifest 哈希按补后计算；同步上游若换 Python 版本，
文件名与此处 soname 要一起改。同时错误浮现补齐：PyLoader init 失败不再降级
SpiderNull 静默空白，返回抛 ExtractException 的 FailingSpider；SiteViewModel/
LiveViewModel 放行 PyException（按类名识别）浮「Python 源运行出错：…」。

## 第 153 版真机仍空白：旁证纠正与诊断版（2026-12-21 晚）

用户纠正：报 `UnsatisfiedLinkError libpython3.10.so not found` 的截图是**另一个
软件**，不是 AI影视。AI影视真机上 151/152/153 三版表现一致：装模块（153 版导入
modules-all 总包）开「百合DB库多目录」.py 源，源弹自己的 Toast 后首页空白，
从未弹过错误；152 版加的 FailingSpider/PyException 错误浮现没触发。SONAME 缺失
在 AI影视是否真是根因没有独立真机证据，152/153 的补标记只是同类机制修复。

已排除（实查）：153 版 modules-all 总包内嵌 module-python 分包与单独分包哈希
一致、libpython3.10.so 带 SONAME；本地导入整体删旧目录再搬入、无版本跳过，
旧文件不会残留。Toast 能弹说明解释器已启动、脚本 init 已执行，失败点在
homeContent 之后：脚本正常返回空（DB 目录读不到/ext/权限）、30 秒超时、
返回 JSON 解析失败（IOException）、native 链接失败（LinkageError 是 Error
不是 Exception）此前都会被吞成空白无提示，152 版错误浮现只覆盖 init 失败与
PyException，所以没触发。该源在拆模块前（147 版内置）是否正常无记录，未知。

第 154 版诊断：chaquo Spider 记录 init 成功/ext 长度、homeContent 与
homeVideoContent 返回长度/开头/耗时/异常（python-spider 标签）；SiteApi 记录
解析后 types/list 计数，Python 源两者都空时抛 ExtractException 浮明确提示；
SiteViewModel 浮现超时/LinkageError/解析失败。用户复测后按界面文案或日志中心
python-spider 记录定位，再修对应层。

## 未验证项

- `ignoreAssetsPatterns` 的 `!chaquopy` 在 AGP 9.2.1 是否真把整目录排除：
  以 CI 后下载 APK 实查为准，不成立则迭代。
- merged assets / merged native libs 中间产物布局：packageModules 用全树搜索兜底，
  找不到会 loud 失败（GradleException），不会静默发空包。
- addAssetPath 后 AssetFinder/ctypes find_library 在真机上的行为：只能真机验。
- armeabi-v7a 同理（文件清单同名，大小不同）。

## 第 155 版：PyObject is closed 与分类空无提示（2026-12-22 早）

154 版百合DB源首页真机出内容后，用户在实验室/本地源页触发
「Python 源运行出错：ValueError: PyObject is closed」；清除软件数据后提示消失；
随后百合DB源分类出、当前分类内容区只剩空状态无提示。

根因（代码+Chaquopy 官方文档）：同一 Python 对象在 Java 侧的全部引用是同一个
PyObject，close 一处其余全部失效。chaquo Spider 此前在 toStr/toBool/proxy/依赖
循环里 close 返回值——bool 单例（manualVideoCheck/isVideoFormat）、小整数、
脚本缓存复用的字符串/列表被关后，下次拿到同一对象即抛 PyObject is closed；
Loader 非预载路径还 try-with-resources 关了 spider() 返回 tuple。清数据有效是
因为进程与缓存状态一并重置、被关对象不再被复用，不是数据本身坏了。修复：
Spider/Loader 统一不 close 任何 PyObject（GC 自动释放，官方文档明示非必需），
接线测试钉住不许回来；PyLoader 取用前淘汰已 destroy 的缓存实例并重建。

分类层：categoryContent 此前无诊断记录、空列表只剩 UI 空状态，execute() 错误
只塞 Result 不弹提示（分类页 UI 不读 msg）。现 categoryContent 走 callLogged
记录返回/异常，SiteApi 记分类解析计数、Python 源第一页空列表抛 ExtractException
浮明确提示，SiteViewModel 对分类/详情错误与首页同口径弹文案。

补记（2026-12-23 第 158 版）：155 版分类/详情错误文案真机没弹出来。代码对照：
execute() 回调跑在后台执行器线程，errorNotifier 直接 Notify.show 弹 Toast，
而 Toast 必须在主线程；首页与搜索路径都切了主线程，唯独这条没切，提示疑弹
失败被吞（未真机证实）。修复在 Notify.show(String) 入口统一判断：非主线程
App.post 切回，全仓 847 处 Notify.show 调用一并受益，不再逐处切。接线测试
NotifyMainThreadWiringTest 钉住。
