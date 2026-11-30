# X Pro → Twitter Hide Ads 功能移植评估

- 评估对象：`D:\UGit\X Pro`（XAdSlim 2.9.0 / versionCode 26）
- 新基座：`D:\UGit\X Pro\TwitterHideAds`（Twitter Hide Ads 3.1.0 / versionCode 35 / HEAD `02516fa`）
- 结论日期：2026-11-30
- 许可证：两边均为 GPL-3.0；移植文件保留原版权头，并在 `NOTICE.md` 记录来源。

## 0. 先说结论

1. **X Pro 的广告过滤主链不要移植。** X Pro 的 `filterList`/`filterMap` + 最多 260 个列表方法钩子 + `promoted-*` 字符串判断，已经被 Twitter Hide Ads 的 Compose render-boundary 前置拦截 + Brainfuck 策略核心全面取代。新基座在广告条目被绘制前就返回 `null`，没有空白占位和闪烁；还额外覆盖 Video Tab 数据集和 X 12.37 的 Google SSP RTB 广告。把 X Pro 的列表过滤叠上去只会增加误伤面和维护成本。
2. **值得移植的是 X Pro 的差异化外围能力，按价值排序：**
   - **媒体下载套件**（长按保存、分享面板注入、剪贴板通知、原图/最高码率、MediaStore 保存、进度/取消）——新基座完全没有，是最明确的差异化。
   - **配置中心**（程序化 ConfigActivity + CfgProvider + 即时同步 + 统计展示）——新基座没有 UI，这是第二个差异化。
   - **自定义内容屏蔽**（账号黑名单、正文/回复关键词、追加推广前缀/类名、保留 upsell 开关）——新基座只按 promoted 语法判断，无法按用户规则过滤。
   - **辅助入口与诊断**（分享注入、长按菜单、剪贴板、日志/统计）——可逐步补齐。
3. **不建议移植：** `AntiDetect`（对 `File`/`Runtime`/`PackageManager`/`String` 做全局钩子，和广告过滤无关，风险大）、X Pro 的 `DownloadService` 作为 Service 的壳（LSPosed 注入宿主的组件解析限制，X Pro 自己也只把它当 manifest 占位）、旧版 `XC_*` 桩和 `build.sh`。
4. **最大风险不是代码，而是 X 版本。** Twitter Hide Ads README 的实测版本是 X 12.28.0 / 12.37.2 / 12.23.1，exact profile 只覆盖 12.7.1 / 12.8.0，其余走自适应边界发现；X Pro 的验证版本是 X 12.39.0 / 12.41.0。**如果日常使用的是 12.39/12.41，必须先验证新基座能否找到 render boundary**。找不到时上游是 fail-open（不拦截），会出现“换了更好的基座，广告反而回来了”。这是 P0，不是普通兼容性备注。

## 1. 两个基座的差异

| 维度 | X Pro（XAdSlim） | Twitter Hide Ads |
|---|---|---|
| 拦截层 | 列表返回后过滤（`filterList` / 详情 `filterMap`） | Compose render boundary 前置拦截（`chain.proceed()` 前返回） |
| 广告判定 | 类名含 `promot` + 字符串含 `promoted-tweet-` 等 8 类前缀 + 容器类名 | URT entry id 严格语法（`post.bf`）、PromotedMetadata、bounded action fallback，Brainfuck AOT |
| 覆盖范围 | 时间线/详情/搜索（靠类名扫描），无 Video Tab/RTB | Home、详情、搜索共享 boundary；Video Tab 数据集过滤；RTB 广告过滤 |
| Hook 数量 | 最多 260 个方法，列表/Map 返回类型 | 9 个左右 render boundary（12.28）+ Video/RTB 方法 |
| 安全策略 | 丢超过 2/3 放弃、详情首条保根推 | 任何分类失败保留帖子（fail-open），boundary witness 12 次无 post 模型自动卸载 |
| 配置 | ConfigActivity + CfgProvider + 广播/文件兜底 | 无配置 UI，无持久化组件 |
| Hook API | 旧 `XposedBridge`/`XC_MethodHook`（legacy stubs） | libxposed API 102，`XposedInterface.Hooker` / `Chain` |
| 构建 | `build.sh` + javac + D8 + aapt2 | Gradle/AGP 9.2.1 + NDK + CMake + Brainfuck 生成 |
| 媒体能力 | 完整 | 无 |
| 包名 | `me.yg.xadslim` | `io.github.mrxsin.twitterhideads` |

## 2. 功能逐项判定

图例：**不搬** = 上游已覆盖/不需要；**直搬** = 纯 Java 逻辑几乎原样；**改搬** = 保留逻辑、改 Hook/上下文/配置；**重做** = 架构不同，需要新实现；**可选** = 第一版可不做。

### 2.1 广告过滤（不搬）

| 功能 | X Pro 位置 | 判定 | 说明 |
|---|---|---|---|
| 时间线推广推文过滤 | `XAdSlim.filterList`（`src/me/yg/xadslim/XAdSlim.java:640`） | 不搬 | 新基座 `TwitterAdBlocker.installResolvedBoundary`（`TwitterHideAds/.../TwitterAdBlocker.java:191`）在 render 前拦截，效果更好 |
| 详情页/评论区广告 | `filterMap`（`XAdSlim.java:675`） | 不搬 | 详情、搜索共用 render boundary；根推天然保留，不需要 X Pro 的“首条保根推”逻辑 |
| 搜索页广告 | X Pro 类名扫描 | 不搬 | 新基座 boundary 语法覆盖 search-conversation-*；上游 README 注明搜索未真机观察，但代码路径相同 |
| Video Tab 广告 | 无 | 上游已有 | `VideoDatasetFilter` + `VideoDatasetResolver` |
| Google SSP RTB 广告 | 无 | 上游已有 | `RtbAdFilter`（X 12.37+） |
| 8 类 `promoted-*` 前缀 | `XAdSlim.initBuiltins` | 不搬 | `post.bf` 的 entry grammar 比字符串 contains 更严格，误伤更少 |
| 会员/订阅 upsell 卡片 | `DROP_CLASSES` + `keep_upsell` | 可选 | 新基座不按这条类名规则；如仍要“保留 upsell”，用追加类名白名单实现 |
| 重复列表去重 `DONE_LISTS` | `XAdSlim.filterList` | 不搬 | render boundary 每个条目只走一次，没有 X Pro 的多钩子重复问题 |
| 2/3 安全阀 | `guardTripped` | 不搬 | 上游 fail-open + witness 机制已覆盖 |

### 2.2 自定义内容屏蔽（改搬）

| 功能 | X Pro 位置 | 判定 | 新基座落点 / 改造 |
|---|---|---|---|
| 账号黑名单（整条隐藏） | `accountHit`（`XAdSlim.java:1155`），在 `computeDrop` 中按字符串包含判断 | 改搬 | 新建 `UserFilter.java`，在 `TwitterAdBlocker.installResolvedBoundary` 调 `classifyPacked` 前判断 `shouldBlock(postModel, boundary)`。优先读作者对象的 screenName/name；读不到再用有界字符串扫描做兼容模式（误伤更高，默认关）。 |
| 正文关键词 | `kwHit`（`XAdSlim.java:1175`）+ `POST_KWS` | 改搬 | 复用 `BundledAdPatterns.DirectAccess.stringFields`（已经缓存了 render model 的 CharSequence 字段），只扫正文类字符串；跳过 `@` 开头、`http` 开头、纯 ID。 |
| 回复关键词 | `REPLY_KWS` + `isReply` 启发式 | 改搬（可后置） | 先用“模型字符串含 `in_reply_to` / `reply-`，或类名含 Replying/ReplyContext”的启发式；默认关，避免误伤。 |
| 追加推广前缀（用户自定义） | `extra_prefix` / `DROP_VALUES` | 改搬（低风险） | 新建 `ExtraRuleStore`：每条规则对 `postModel` 的类名和字符串字段做前缀/包含匹配；命中直接 block。可让用户在新广告格式出现时不用等模块更新。 |
| 追加屏蔽类名（前缀） | `extra_class` / `DROP_CLASSES` | 改搬（低风险） | 同上，类名前缀匹配；加 `keep_upsell` 白名单例外。 |
| 全局总开关 / 调试日志 | `off` / `log` | 改搬 | `ConfigStore.filterEnabled()` 在 boundary 入口短路；日志走 `ModuleRuntime.log`。 |

**策略层注意：** 上游 AGENTS.md 要求生产逻辑用 Brainfuck + XAX。账号/关键词的动态字符串匹配不可能全部塞进静态 Brainfuck；建议保持“Java 负责事实提取，Brainfuck 负责最终判定”的边界：
- 新增 `OP_USER_BLOCK = 0x13`（ABI 1.1）请求：`flags`（accountEnabled/keywordEnabled/replyOnly/extraRuleHit）+ `accountHit`/`keywordHit` 布尔位；
- `filter.bf` 只做布尔组合并返回 `BLOCK/KEEP`；
- 字符串包含、作者字段读取、规则匹配留在 Java（它们本来就是 Java 对象事实）。
如果第一版想省时间，可先做 Java `UserFilter` 并在代码注释/TODO 标明后续迁入 `filter.bf`；不要把它伪装成 Brainfuck 策略。

### 2.3 媒体下载（直搬 + 重做组件）

| 功能 | X Pro 位置 | 判定 | 说明 |
|---|---|---|---|
| 推文 ID 提取 | `MediaSaver.pickId`（`src/me/yg/xadslim/MediaSaver.java:30`） | 直搬 | 纯 Java 正则，包含 twitter/x.com/status、纯数字 |
| 媒体对象反射取直链 | `MediaSaver.findMediaUrl`（`MediaSaver.java:42`） | 直搬 | 深度 ≤3、≤40 URL、图片升级 orig、视频按 WxH 面积选最高 |
| JSON 解析/图文混合 | `mediaUrls` / `collect`（`MediaSaver.java:185/212`） | 直搬 | 正确处理 `\/`、`\uXXXX`；图文混合时图片在前 |
| syndication token | `syndicationToken`（`MediaSaver.java:101`） | 直搬 | `((id/1e15)*PI) base36`，去 0 和小数点 |
| 稳定文件名 | `stableName`（`MediaSaver.java:337`） | 直搬 | `X_<id>_<key尾段><ext>` |
| 下载/重试/进度 | `SaveEngine`（`src/me/yg/xadslim/SaveEngine.java:35`） | 直搬 | MediaStore is_pending 发布/回滚、existingSize 去重、2 次重试、400ms 节流、30s 停滞看门狗 |
| 下载队列/通知/取消 | `DownloadService.enqueue`（`DownloadService.java`） | 重做 | 不继承 `Service`，改名 `MediaDownloadManager`：静态 `enqueue(Context, SaveRequest)` + 固定 3 线程池 + `TASKS` 去重 + 通知取消广播。新基座 compileSdk36 可直接用 `NotificationChannel` API，不需要 X Pro 的反射。 |
| 分享面板注入 | `ShareHook.install`（`src/me/yg/xadslim/ShareHook.java:24`） | 改搬 | 旧 `Activity.startActivity`/`Instrumentation.execStartActivity` 钩子改写成 API102 `Hooker`；`EXTRA_INITIAL_INTENTS` 注入逻辑保留 |
| 长按媒体菜单 | `LongPressHook.install`（`src/me/yg/xadslim/LongPressHook.java:38`） | 已落地（固定锚点） | 已按 X 12.39/12.41 固定锚点落地 `LongPressHook.java`（g4/f4/media.w，见 §10）；X 12.28/12.37 等版本需补 `MediaAnchorResolver`（DexKit 形状查找）。 |
| 剪贴板监听 | `ClipboardHook` | 改搬 | API102 hook `ClipboardManager.setPrimaryClip`；30s 去重；通知依赖 X 的 POST_NOTIFICATIONS，失败降级 Toast。默认关。 |
| ACTION_SEND 入口 | `MediaSaveActivity` | 可选 | 程序化 Activity 可直接搬，manifest 注册 `text/plain`；用于“分享到 X Pro 保存媒体”。 |
| 短信/其他应用分享替换 | `ShareHook.hookRes/hookAppIcon` | 可选 | 侵入性高，默认关；第一版可不做 |
| 前台 Service | `DownloadService extends Service` | 不搬 | LSPosed 模块组件在宿主包解析不到；X Pro 注释已说明 ColorOS 拦截 FGS。必须进程内跑。 |

### 2.4 配置与运维（改搬）

| 功能 | X Pro 位置 | 判定 | 说明 |
|---|---|---|---|
| 程序化配置界面 | `ConfigActivity`（`src/me/yg/xadslim/ConfigActivity.java:34`） | 直搬 | 纯 Java View，无 XML layout；改成新包名/文案，删掉新基座不支持的选项 |
| 配置存储/跨进程通道 | `CfgProvider`（`src/me/yg/xadslim/CfgProvider.java`） | 直搬 | authority 改 `me.yg.xpro.cfg`；manifest 注册 `provider`；保留 prefs + `files/cfg.bak` 双备份 |
| 配置即时同步 | `ContentObserver` + `ACTION me.yg.xadslim.CONFIG` 广播 | 改搬 | X 进程 `bootstrap` 注册 observer；`ConfigStore.apply(raw)` 更新 volatile 规则；安装期开关（长按/分享/剪贴板）提示重启 X |
| 统计展示 | `publishStat` / `stat` | 改搬 | `PolicyStats` 增加 `userBlocked`、`boundaryBlocked` 等计数，通过 CfgProvider `stat` 行上报；ConfigActivity 显示 |
| 调试日志 | `log` 配置 | 改搬 | `ModuleRuntime.log` 统一；避免直接 `XposedBridge.log` |
| 配置导出 | `exportCfg` 的 `su` 写文件 | 不搬 | 依赖 root，改用 SAF/分享导出；第一版可只保留备份文件 |

### 2.5 明确不搬

| 项 | 原因 |
|---|---|
| `AntiDetect.java`（`File.exists`/`Runtime.exec`/`PackageManager.getPackageInfo`/`String.contains` 等全局钩子） | 与广告过滤无关；全局替换 JDK/Android 方法风险高，容易和 X 自身、其他模块冲突。需要时做成独立可选模块，不放进主模块。 |
| `hookLists` 260 方法扫描 / `filterList` / `filterMap` | 已被 render boundary 取代，保留只会增加误伤和维护面。 |
| `XC_MethodHook` / `XposedBridge` legacy stubs | 新基座用 libxposed API102，统一 `ModuleRuntime.hook`。 |
| `build.sh` / `javac --release 8` / `android-4.1.1.4.jar` | 新基座是 Gradle + compileSdk36 + NDK；直接采用上游构建链。 |
| `DownloadService` 的 Service 外壳 | 组件解析限制；改为进程内 `MediaDownloadManager`。 |
| `native_save`（X Pro 待办，默认关） | 未完成的功能不进入移植范围。 |

## 3. 目标架构

```text
X 进程
  Application.attach
        │
        ├─ ConfigStore.load(context) ── CfgProvider(content://me.yg.xpro.cfg)
        │        └─ ContentObserver / broadcast → 更新 UserFilter、ExtraRuleStore
        │
        ├─ TwitterAdBlocker.installResolvedBoundary
        │        │
        │        ├─ UserFilter.shouldBlock(postModel)       ← 账号/关键词/追加规则
        │        ├─ BundledAdPatterns.classifyPacked()      ← 广告分类
        │        │       └─ NativePolicy → post.bf / action.bf
        │        └─ PROMOTED ? return null : chain.proceed()
        │
        ├─ VideoDatasetFilter / RtbAdFilter                 ← 上游已有
        │
        └─ 媒体链路
               LongPressHook / ShareHook / ClipboardHook / MediaSaveActivity
                        │
                        └─ MediaDownloadManager.enqueue
                               └─ SaveEngine.run → MediaStore (Pictures/X, Movies/X)
```

关键原则：**广告判定必须在 `TwitterAdBlocker.installResolvedBoundary` 内完成，不要在 `hookLists` 之外再挂一套列表过滤。** 自定义规则只是在送进 Brainfuck 之前增加一个“用户明确配置的黑名单”前置条件；它不能替代上游的 promoted 判定。

## 4. 文件级映射

| X Pro 文件 | 新基座目标 | 动作 | 备注 |
|---|---|---|---|
| `src/me/yg/xadslim/MediaSaver.java` | `app/src/main/java/my/MrxSiN/twitterhideads/media/MediaSaver.java` | 直搬 | 改 package/import；无 Android 依赖，先跑 JVM 单测 |
| `src/me/yg/xadslim/SaveEngine.java` | `.../media/SaveEngine.java` | 直搬 | 依赖 `Context`/`MediaStore`；compileSdk36 下可去掉旧反射 |
| `src/me/yg/xadslim/DownloadService.java` | `.../media/MediaDownloadManager.java` | 重写类壳 | 保留 `enqueue`、3 线程池、`TASKS`、通知取消；不 extends Service |
| `src/me/yg/xadslim/SaveRequest.java` | `.../media/SaveRequest.java` | 直搬 | 纯数据类 |
| `src/me/yg/xadslim/MediaSaveActivity.java` | `.../ui/MediaSaveActivity.java` | 可选直搬 | manifest 注册 `ACTION_SEND` `text/plain` |
| `src/me/yg/xadslim/LongPressHook.java` | `.../hooks/LongPressHook.java` | 重做锚点 | 用 `MediaAnchorResolver` 按字段形状找 g4/f4/media.w 等价类；保留 Dialog 逻辑 |
| `src/me/yg/xadslim/ShareHook.java` | `.../hooks/ShareHook.java` | 改搬 | 旧 `XC_MethodHook` → `ModuleRuntime.hook` + `Chain`；保留 URL 提取和 `EXTRA_INITIAL_INTENTS` |
| `src/me/yg/xadslim/ClipboardHook.java` | `.../hooks/ClipboardHook.java` | 改搬 | API102 hook；通知失败降级 |
| `src/me/yg/xadslim/ConfigActivity.java` | `.../ui/ConfigActivity.java` | 直搬/裁剪 | 删 `detail_ads`、`native_save`、`anti` 等新基座无对应项；加 `filter` 总开关、下载开关 |
| `src/me/yg/xadslim/CfgProvider.java` | `.../config/CfgProvider.java` | 直搬 | authority 改 `me.yg.xpro.cfg`；加调用 UID 校验 |
| `src/me/yg/xadslim/XAdSlim.java` 的配置解析 | `.../config/ConfigStore.java` | 抽离 | 只保留 `tokens()`、`applyConfig()`、默认值；删掉过滤主链 |
| `src/me/yg/xadslim/AntiDetect.java` | 不进入主工程 | 不搬 | 如需要另建模块 |
| `tests/UnitAccept.java` | `app/src/test/java/.../MediaSaverTest.java` | 改写 | 保留媒体解析用例；JUnit 4 + 上游已有 testImplementation |
| `AndroidManifest.xml`（X Pro） | `app/src/main/AndroidManifest.xml`（新基座） | 追加 | Activity/Provider 注册；权限：INTERNET、POST_NOTIFICATIONS；媒体保存 API29+ 可不需要 WRITE_EXTERNAL_STORAGE |
| `build.sh` | `app/build.gradle.kts` | 丢弃 | 采用上游 Gradle/CMake；applicationId 改 `me.yg.xpro` |

## 5. 分阶段实施

### P0 基座验证（0.5–1 人日，必须先做）

1. 在 X 12.39.0/12.41.0（或你日常版本）安装上游 3.1.0，开启日志，确认：
   - 日志出现 `enforcement=ACTIVE_ADAPTIVE`（或 exact），不是 `FAIL_OPEN_NO_BOUNDARY`；
   - Home、详情、搜索各刷 20 条，promoted 广告为 0；
   - Video Tab 与 RTB 路径不崩溃。
2. 若 fail-open：先补 12.39/12.41 的 exact profile 或扩展 `AdaptiveHookResolver` 的边界特征；**不要先写媒体/配置代码**，否则基座不稳定没有意义。
3. 记录 X 版本/versionCode/Android 版本/框架版本到 `docs/releases`，作为后续回归矩阵。

**验收：** 在目标 X 版本上 `ACTIVE_ADAPTIVE` 或 exact，广告拦截实测有效；否则暂停移植，先解决基座兼容。

### P1 媒体下载内核（2–3 人日）

1. 复制 `MediaSaver.java`、`SaveRequest.java`、`SaveEngine.java`，改包名，跑 `UnitAccept` 的媒体用例。
2. 把 `DownloadService` 改造成 `MediaDownloadManager`（静态 enqueue、3 线程、通知、取消）。
3. 长按入口已按 X 12.39/12.41 固定锚点落地（`LongPressHook`）；分享入口仍需 `ShareHook`，它不依赖混淆锚点，建议下一步补。
4. 在 Android 10+ 真机验证：单图、视频、图文混合、GIF、重名文件、取消、断网重试。

**验收：** 从 X 分享一条推文到“下载媒体”，Pictures/X、Movies/X 出现正确文件；进程被杀/旋转不崩；无重复下载。

### P2 配置中心（2–3 人日）

1. 搬 `CfgProvider` + `ConfigActivity`，manifest 注册；authority/包名改 `me.yg.xpro.cfg`。
2. 抽 `ConfigStore`：默认值、`tokens()`、配置变更监听；在 `ModuleMain.bootstrap(context)` 最早加载。
3. 配置 UI 只保留新基座支持的项：账号/关键词/追加前缀/追加类名/长按/分享/剪贴板/日志/下载质量；删掉 `detail_ads`、`anti`、`native_save`。
4. 统计条：接 `PolicyStats`，显示边界拦截数、自定义过滤数、策略失败数、钩子数。

**验收：** 改配置后回到 X 不重启即生效（安装期开关除外）；配置重启/升级不丢；统计能刷新。

### P3 自定义屏蔽（3–5 人日）

1. `UserFilter`：作者字段提取（严格模式）+ 字符串兼容模式；`ExtraRuleStore` 前缀/类名匹配。
2. 在 `installResolvedBoundary` 的分类前调用；保证 `PROMOTED` 判定不受影响，只有用户规则命中才 block。
3. 若按 AGENTS 要求把最终布尔判定放进 Brainfuck：扩 ABI `OP_USER_BLOCK`，新增 `filter.bf`，更新 `BfAbi`/parity tests；否则在代码注释里明确“待迁移”。
4. UI 增加规则测试功能（输入一段文本/账号，预览是否命中），避免用户误配置后全时间线清空。
5. 用假模型/真机回归：账号误伤、短关键词、回复/非回复、大小写、Unicode。

**验收：** 配置账号后该账号整条消失；关键词只命中正文；追加前缀能拦截一个新格式；不会把普通推文误删；性能每帧额外 < 0.1ms（可用 PolicyStats 计时）。

### P4 触发入口（2–3 人日）

1. `LongPressHook`：用 DexKit/字段形状找 media 对象构造器；先做“保存此媒体”，再做“保存全部”。
2. `ClipboardHook`：复制推文链接后通知；Android 13 通知权限缺失时改 Toast。
3. `MediaSaveActivity`：ACTION_SEND 入口。
4. 可选：分享面板“短信→下载”替换，默认关闭。

**验收：** X 12.39/12.41 长按图片/视频出现菜单；分享面板有入口；复制链接通知可点；不影响 X 原生长按菜单。

### P5 发布（1 人日）

1. applicationId `me.yg.xpro`、versionName `4.0.0-xpro.1`、versionCode 400；保留 namespace `my.MrxSiN.twitterhideads` 减少 diff。
2. 更新模块描述/README/NOTICE：说明基于 Twitter Hide Ads 3.1.0（GPL-3.0）+ X Pro 移植代码。
3. 构建 `./gradlew :app:assembleRelease`；签名走环境变量（上游 build.gradle.kts 已支持）。
4. 真机回归矩阵：Android 10/13/14/16 + X 12.28/12.37/12.39/12.41（能拿到的版本）。

**预计总投入：** 10–16 人日（不含 X 版本适配的不可控时间）。

## 6. 关键改造点

### 6.1 Hook API：legacy → libxposed API 102

X Pro 的每个 `XC_MethodHook` 都要改写。模式：

```java
// X Pro (legacy)
XposedBridge.hookMethod(method, new XC_MethodHook() {
    @Override protected void beforeHookedMethod(MethodHookParam p) {
        if (intercept((Intent) p.args[0])) p.setResult(null);
    }
});

// Twitter Hide Ads (API 102)
ModuleRuntime.hook(method, chain -> {
    List<Object> args = chain.getArgs();
    if (!args.isEmpty() && args.get(0) instanceof Intent
            && intercept((Intent) args.get(0))) {
        return null; // void method: skip original
    }
    return chain.proceed();
});
```

- 构造函数用 `api.hook(constructor).intercept(...)`；需要读构造后的对象时用 `chain.getThisObject()`（以 API 102 实际方法名为准）。
- 所有 hook 统一走 `ModuleRuntime.hook`，异常 catch 后 fail-open；不要直接 `XposedBridge.log`。
- 对 Compose/Android 内联方法，必要时 `ModuleRuntime.deoptimize(caller)`（上游 `TwitterAdBlocker` 已示范）。

### 6.2 配置 Provider 安全

`CfgProvider` 必须 `android:exported="true"`，因为 X 进程（com.twitter.android）和模块 APK 是不同 UID 才能读配置。建议在 `query/update` 里校验调用方：

```java
private boolean callerAllowed() {
    int uid = android.os.Binder.getCallingUid();
    if (uid == android.os.Process.myUid()) return true;
    try {
        return getContext().getPackageManager().getNameForUid(uid)
                .equals("com.twitter.android");
    } catch (Throwable t) { return false; }
}
```

如果不想暴露 provider，可改用广播+文件兜底，但跨进程可靠性不如 provider；X Pro 的 provider 方案已经验证过。

### 6.3 MediaDownloadManager

X Pro 的 `DownloadService` 实际逻辑全在静态 `enqueue` 里；直接改成普通类即可：

- `private static final ExecutorService POOL = Executors.newFixedThreadPool(3);`
- `TASKS` 用 `ConcurrentHashMap<String, Task>` 去重；
- `NotificationChannel` 用 API 26+ 原生类（compileSdk36 无需反射）；
- 取消广播用 `Context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)`（API 33+ 用新重载；低版本兼容旧重载）；
- 不要 `startService`；直接 `POOL.submit`。
- Android 10+ MediaStore 用 `RELATIVE_PATH = Pictures/X` 或 `Movies/X`；API 26–28 需要 `WRITE_EXTERNAL_STORAGE`，建议媒体功能只对 `Build.VERSION.SDK_INT >= 29` 启用，低版本提示不支持。

### 6.4 自定义过滤与 Brainfuck

如果选择扩 ABI：

1. `brainfuck/constants.txt` 增加 `OP_USER_BLOCK = 0x13`、`OP_USER_BLOCK_RESPONSE` 等常量；`tools/bftool/gen.py` 重新生成 `BfAbi.java` / `bf_abi.h`。
2. 新增 `brainfuck/src/filter.bf`：输入 flags + 命中位，输出 `BLOCK=1/KEEP=0`；保持无副作用、可单测。
3. `PolicyFrame` 增加 request 编码；`NativePolicy` 增加对应 native 入口；Java 侧 `UserFilter` 只负责生成 flags。
4. 更新 `docs/policy` 与 parity tests；不要绕过 `checkBrainfuck`。

如果第一版不扩 ABI：`UserFilter` 在 Java 里直接返回 boolean，但把“动态规则匹配”标注为 host fact 层，并保留后续迁移 TODO。不要为了“纯 Brainfuck”把字符串匹配硬塞进 BF，性能和维护都会变差。

### 6.5 长按锚点

X Pro 的 `g4/f4/media.w` 只对 12.39/12.41 静态取证；Twitter Hide Ads 支持 12.28/12.37。推荐：

- 先用 `DexKit` 找“构造器参数/字段中包含 media 对象（字段名含 media、photo、video、image，字段类型有 url/width/height 等）”的类，按候选评分；
- 保留 X Pro 的 `findMediaUrl` 反射兜底：即使锚点不完全准确，只要拿到 media 对象就能解析；
- 先只做“长按媒体保存此媒体”，分享入口先上线；长按锚点失败时 fail-open，不影响 X 原生菜单。

## 7. 测试与验收

### 7.1 JVM 单测（直接搬 X Pro 用例）

- `MediaSaver.pickId`：twitter/x.com/status、statuses、纯数字、无 ID。
- `MediaSaver.mediaUrls`：图文混合、图片 name=orig 升级、视频最高像素、重复图片去重。
- `MediaSaver.collect`：vxtwitter、fxtwitter、syndication 三种 JSON；非 twimg 链接忽略。
- `MediaSaver.syndicationToken`：已知 ID 的固定值。
- `MediaSaver.stableName`：扩展名/MIME 边界。

### 7.2 真机验收

| 场景 | 期望 |
|---|---|
| Home/详情/搜索各 20 条 | 0 promoted；无空白/闪烁 |
| Video Tab 连续翻页 | 无 promoted 视频；分页不崩 |
| 配置账号黑名单 | 该账号整条消失，其他账号正常 |
| 关键词含短词/大小写 | 只命中目标；不误删普通推文 |
| 分享推文链接 | 出现“下载媒体”入口；保存成功 |
| 长按图片/视频 | 出现“保存此媒体”；取消露出原生菜单 |
| 复制推文链接 | 通知可点；无通知权限时 Toast |
| 配置保存后回 X | 开关即时生效（安装期开关重启 X） |

### 7.3 回归基线

每次 X 更新后：先跑上游 `checkBrainfuck`/JVM 测试，再在真机看 `enforcement=ACTIVE_ADAPTIVE`；如果 fail-open，先补 profile，不要发布。

## 8. 风险与回滚

| 风险 | 影响 | 对策 |
|---|---|---|
| X 12.39/12.41 自适应边界找不到 | 广告不拦截（fail-open） | P0 先验证；必要时补 exact profile/边界特征；保留 X Pro APK 作为回滚 |
| 长按锚点随 X 版本变化 | 长按菜单不出现 | DexKit 形状查找 + 反射兜底；分享入口不受影响 |
| 配置 Provider 被其他应用读写 | 配置泄露/篡改 | 调用 UID 校验；authority 不对外宣传；敏感项（账号/关键词）只存本地 |
| 媒体保存权限/通知权限 | 下载失败或无通知 | API29+ 才启用 MediaStore；通知失败降级 Toast；README 说明 |
| 自定义关键词误伤 | 正常推文被隐藏 | 默认关闭；规则测试预览；只扫正文类字段；短词最小长度限制 |
| 移植代码与上游 AGENTS 冲突 | 审查/维护成本 | 新增功能放独立包；核心广告策略不碰 `post.bf`；提交前跑上游测试 |
| GPL 合规 | 分发风险 | 保留 LICENSE/NOTICE，公开对应源码；新增文件头注明来源 |

## 9. 建议的第一版（MVP）

**做：**
1. 上游 3.1.0 广告核心（不动）。
2. 媒体下载：`MediaSaver` + `SaveEngine` + `MediaDownloadManager` + 长按菜单（已落地固定锚点；分享入口待补）。
3. 配置中心：`ConfigActivity` + `CfgProvider` + `ConfigStore` + 统计条。
4. 追加推广前缀/类名（低风险、立即可用的差异化）。

**后置：**
- 账号/关键词过滤（需要作者字段提取和误伤测试，P3）。
- 长按菜单跨版本锚点适配（DexKit `MediaAnchorResolver`）。
- 剪贴板/短信替换/ACTION_SEND（P4/P5）。
- AntiDetect（独立模块）。

**一句话：** 新基座负责“过滤得更干净”，X Pro 负责“能配置、能下载、能按自己的规则屏蔽”；两边重叠的列表过滤代码全部丢掉，不要把旧包袱搬进新仓库。

## 10. 实施状态（2026-11-30）

已落地（媒体下载第一批）：

- `MediaSaver.java`、`SaveRequest.java`、`SaveEngine.java`、`MediaContext.java`：从 X Pro 移植到 `my.MrxSiN.twitterhideads` 包；`SaveEngine` 仍走 MediaStore `relative_path` + `is_pending`，因此由 `ModuleMain.installMediaDownloader` 统一限制为 **Android 10（API 29）及以上**，低版本只记日志并跳过，避免在 API 26–28 上写不存在的列。
- `MediaDownloadManager.java`：不继承 `Service`，进程内固定 3 线程池；每个任务独立 `SaveEngine`、独立通知 id；取消广播按 notification id 精确取消；通知/通道使用 API 26+ 原生类，API 33 注册接收器带 `RECEIVER_NOT_EXPORTED`。
- `LongPressHook.java`：libxposed API 102 版本；锚点仍为 X 12.39.0/12.41.0 静态取证的 `com.x.urt.items.post.g4` / `f4` / `media.w`，尚未实现 DexKit 形状查找，跨版本需补 `MediaAnchorResolver`。
- `MediaContext.java`：id 与媒体直链分开记录时间戳，避免 f4 没有 g4 时把上一条推文的 id 当成当前推文，导致“保存全部媒体”下错推文。
- `ModuleMain.java`：`installMediaDownloader(context)` 移到 `NativePolicy.load()` 之前，媒体功能不依赖 Brainfuck 策略核心；失败仍只影响媒体，不影响广告过滤主链。
- 验证：全量 33 个 main Java 源文件在 Android API 36 + DexKit 2.2.0 + libxposed 102 stub 下 `javac` 通过；`MediaSaver` JVM 冒烟 20/20 通过（图文混合、原图升级、最高码率、GIF 嵌套、ID 提取、token、文件名、MIME）。Gradle `:app:compileDebugJavaWithJavac` 的真实构建因本机首次下载 AGP 9.2.1/Kotlin Gradle Plugin 依赖耗时过长而未完成，后台任务已停止；构建结果以 javac 与 JVM 冒烟为准。

尚未落地：分享面板注入、剪贴板监听、`ACTION_SEND` 入口、配置中心、账号/关键词自定义屏蔽。长按菜单当前只在 X 12.39/12.41 上按固定锚点工作。
