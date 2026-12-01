# LibreTube 个人定制版 · 维护与许可证说明

## 2.4.0 — 下载生命周期与后台续播（2026-12-01）

- 下载状态使用独立显示快照；校验发现文件损坏时立即刷新，避免继续显示下载完成。
- 取消下载主动关闭 Raw/SABR 网络请求；删除前等待相关任务停止，并在事务中移除下载及待下载记录，防止暂停、删除后任务重新出现。
- 修正当前音频不可用时的离线前后切歌定位；公共专辑、混合列表与本地数字播单正确区分。
- 媒体按钮启动时先建立前台通知，无可恢复音频时结束空服务；支持后台进程重建后恢复队列、播放位置和本地音频源；自定义播放指令只对本应用开放。
- 播单续听记录迁移到 Room 31，兼容旧记录，纳入备份事务并在恢复时映射本地播单 ID；未播放过的筛选设置同样可恢复；单独备份续听记录时自动携带其本地播单，避免恢复关联丢失。
- 关闭搜索栏后不隐式恢复隐藏关键词；跳转独立时间书签时清理不相关队列。
- 备份写入与读取统一限制清单大小为 32 MiB，避免创建无法恢复的大清单；音频文件另存与导出保持兼容。
- versionCode 86；保留原包名和签名，可覆盖升级，无需卸载。新增数据表不改变既有下载路径，不支持降级安装。
- 验证结果与真机测试范围以本版本发布说明为准。

## 2.3.0 — reliability and listening workflow

- Playback options reconnect to the media session after Android recreates the view or process.
- Known damaged audio remains unavailable until explicitly repaired and validated; playback, export and download rows respect the same persisted availability state. Completed downloads validate a readable audio sample; unreadable backup audio rolls back the restore transaction.
- Offline next/previous, preloading and repeat-all use the same eligible ordering, including a mixed queue with only one downloaded track.
- Backup settings use a typed allowlist and range validation before database changes. Internal preference migration keys are excluded; startup recovers individual invalid settings without clearing the library.
- Playback queue snapshots and small progress checkpoints are separate atomic files. Disk synchronization is confined to IO; v2 and legacy queue preferences remain readable until migration succeeds.
- Each playlist remembers its track, position, author filter, sort and query. The library offers recently listened playlists and searchable time bookmarks (label/title/author).
- Download rows render precomputed file sizes and refresh on availability changes. Progress uses a bounded scale for large files.
- Repeated shares reuse content-verified immutable copies. Share cache admission is bounded (512 MiB, or one larger source), with 24-hour retention and cleanup before new shares. Saving to a user-selected file remains available when cache admission is full.
- Export cancellation closes open read/write streams to unblock cooperative providers. Providers that block before returning a descriptor or ignore closure still require device/provider-specific testing.
- Package identity and signing certificate are preserved; Room schema remains version 30. No account, video playback or automatic deletion of downloaded media is introduced.


这是 [LibreTube](https://github.com/libre-tube/LibreTube) 的独立 fork，用于满足个人使用需求的自定义修改。

## 基本信息

- 上游仓库：https://github.com/libre-tube/LibreTube
- 本仓库：https://github.com/Shjdness/LibreTube
- 基准提交：`b9a486e`（master，2026-11-15）
- 许可证：**GNU GPL 第 3 版或更高版本**（与上游一致，全文见仓库根目录 `LICENSE`）

## 开源协议义务（GPL-3.0）

1. **允许**：自由使用、修改、复制、分发。
2. 仅 **个人 / 内部使用，不对外分发** 时，没有额外义务。
3. 若 **向他人分发** 修改版（APK 或源码），必须：
   - 继续以 GPL-3.0 发布，保留 `LICENSE` 与所有版权声明；
   - 提供 **对应版本** 的完整源代码——发布 APK 时同时明确提供可获取的对应源码，使用固定的提交链接即可定位该构建；
   - 标注所做的修改及其日期（GPL-3.0 §5(a)），本文件与 git 提交记录共同承担这一职责；
   - 不得附加额外限制，不得移除任何 GPL 授权条款；
   - 当 GPL-3.0 §6 的用户产品安装信息条款适用时，一并提供所需的安装信息。
4. **商标**：个人定制版保留上游来源标识。对外分发时应清楚标注该构建来自此 fork，避免造成官方背书或混淆。
5. 第三方依赖（NewPipe Extractor、AndroidX 等）各自保留其许可证，修改时不得移除其声明。

## 分支策略

- `master`：与上游保持一致，仅用于同步。
- `custom`：本仓库的定制修改在此分支进行。

## 同步上游

```bash
git fetch upstream
git checkout master && git merge upstream/master
git checkout custom && git merge master
```

## 构建

参考 `.github/workflows/ci.yml` 与 `CONTRIBUTING.md`。Libreplayer 个人正式版构建任务为 `:app:assembleRelease`。

- JDK 17（Temurin）+ Android SDK（compileSdk 36 / minSdk 26 / targetSdk 36）
- Windows：`gradlew.bat :app:assembleRelease`
- 覆盖升级以 `com.github.libretube.debug` 和既有用户安装证书为准，后续构建递增 `versionCode`。
- 通过本机的 `keystore.properties` 配置同一签名密钥，或使用 Android SDK 的 `apksigner` 对正式 APK 签名。密钥与密码保存在仓库外。
- 发包前，用旧 APK 的数据库和音频文件做 `adb install -r` 验证，并核对新旧签名证书 SHA-256。

## 修改记录

- 2026-11-16：fork 并建立本地工作区，新增本说明文件。
- 2026-11-16：移除相关内容、联网搜索建议、SponsorBlock、应用内升级、捐赠、帮助、关于。设置中保留许可证与源码入口。下载统一选取最高码率音轨，按频道浏览。媒体库播放列表优先播放已完整下载的本地音频。旧数据库升级时保留媒体库、历史和下载记录。
- 2026-11-16：移除视频播放器、视频画中画、分辨率和字幕设置，统一走音频播放。旧播放列表封面从已下载的缩略图或列表条目补取。
- 2026-11-16：更名 Libreplayer，移除登录和同步 UI，资料库改文字行，播放队列统一使用媒体前台服务。保留旧版安装标识及升级签名兼容。

- 2026-11-17：Libreplayer 1.1.0。保存公开书签的曲目与顺序以供离线浏览，用本地关注频道目录替换订阅动态。播单增加长标题换行、发布时间、作者排序和筛选，并让随机播放使用当前筛选结果。数据库自动迁移至 27，保留已有数据。

- 2026-11-17：Libreplayer 1.1.1。统一手动切歌与自动连播的队列顺序，避免等待非音频网络请求，并提前准备下一首音轨。

- 2026-11-17：Libreplayer 1.1.2。修复下载服务空闲后再次启动时的 Android 前台超时。播单按批提交下载，播放器按音频状态显示加载，本地封面与在线封面分开读取。

- 2026-11-18：Libreplayer 1.1.3。分组按最终勾选名单一次保存，统一频道链接与 ID 的勾选匹配，并将分组排序写入数据库。

- 2026-11-18：Libreplayer 2.0.0。统一播单播放与加队列入口，下载待取源任务持久化，关注分组以 Room 为准，并为迷你播放器测量和预留列表空间。

## 2026-11-21 · Libreplayer 2.1.0

- 媒体库采用固定顶部“播单 / 书签”标签，分别保存搜索、排序与滚动位置，记住上次标签，支持管理置顶。
- 离线备份包含书签快照、下载索引与待下载任务。可选 ZIP 导出音频，恢复时检查大小与路径，使用事务写入数据，并兼容旧 JSON 备份。
- 下载页增加任务列表、失败原因、单项恢复、暂停和待解析任务取消。播单记录分页位置，分页失效后可手动重新扫描。
- 播放界面区分连接、网络缓冲和本地读取，显示错误原因，跳过不可用曲目时提示。下一首预解析失败时进行一次有限重试。
- 数据库从版本 28 自动迁移至 29，保持包名和既有签名，支持覆盖安装 2.0.0。

## 2026-11-23 · Libreplayer 2.1.1

- HTTP 分块完整校验后才提交，失败回滚当前分块，兼容服务器忽略 Range 后从头传输，完成文件采用精确长度判定。
- 睡眠定时器由播放服务管理，按单调时钟计算剩余时间，到点淡出、暂停并保存进度，恢复用户原有播放器音量。
- 移除订阅更新轮询及其设置入口，升级时取消旧任务，旧 Worker 保留无联网兼容实现。
- ZIP 音频直接保存在应用下载目录的独立恢复目录，数据库事务只登记元数据。恢复前检查空间，JSON 和 ZIP 清单统一限制体积，并清理中断恢复产生的未登记文件。


## 2026-11-25 · Libreplayer 2.2.0

- 音源解析独立为 AudioSourceResolver，音频领域模型 AudioTrack 不再依赖网络返回对象。队列内容与播放进度分开存储，仅在队列变化时序列化内容，在后台按顺序写入；继续兼容旧队列快照。
- 增加“只播已下载”，关闭播放取源、预加载与队列分页联网；在线状态也优先使用完整本地音频。媒体库、播单与下载页共用关注分组筛选，媒体库增加“继续收听”。
- 下载库可手动检查文件存在、精确长度、音轨及首段采样可读性。异常条目可重新下载，保留播放列表关联；检查不是逐帧校验。下载进行时暂跳过未完成文件。
- 增加“播完本首停止”、可命名时间标记及其备份恢复；暂停至少一分钟后可自动回退 3 / 5 / 10 秒，默认关闭。
- 播放队列改为文字列表，音调折叠到高级选项并校验输入，播放页封面可关闭，移除 DeArrow 请求、模型、提交界面与翻译资源，隐藏技术性缓冲参数，常用界面改为音频措辞。
- Room 从 29 自动迁移至 30。包名、签名保持兼容，versionCode 递增为 82。更新前仍建议导出备份，覆盖安装无需清除数据。

- 验证：28 项 JVM 测试通过；模拟器从 2.1.1 覆盖升级后保留 33 个播单、20 个书签、21 项下载和 3 个分组。完成含音频与时间标记的 ZIP 导出恢复、三种文件异常识别、断网重下载任务保留、两万条旧队列恢复筛选、五秒自动回退、后台连播及播完本首停止测试。未观察到崩溃日志；手机实机及各厂商后台策略尚未复测。


## 2026-11-28 · Libreplayer 2.2.1

- 单首音频导出统一为可恢复的对话框与 ViewModel，下载、播单和播放器共用“另存音频文件 / 分享音频文件”，链接分享单独标明。完整下载的播单条目不再显示重复下载操作。
- 依据实际文件容器签名及音轨检测确定扩展名和 MIME，不依赖备份恢复后的内部文件名。默认“作者 - 标题”，清理非法字符并限制 UTF-8 文件名长度，直接复制原音质，不转码。
- 复制采用 Long 字节计数、取消检查、源文件变更检查及 SHA-256 内容回读校验。不支持回读的目标明确标注未进行回读校验；非空或无法确认的目标受到保护。
- 分享使用隔离的临时副本、具体 FileProvider 和单文件临时读取授权。取消、写入失败或校验失败清理本次目标；持久化记录未完成导出的所属 URI，在进程中断后尝试清理；无法清理时提示用户。
- 保持包名、签名及 Room 30 不变，versionCode 83，覆盖升级保留既有媒体库、书签、标记和下载。

- 验证：35 项 JVM 测试通过；模拟器覆盖安装保留 33 个播单、20 个书签、1 个时间标记、3 个分组及原 21 项下载。WAV、AAC、Vorbis、Opus 样本完成格式/MIME、内容哈希及独立播放器读取、播放和跳转验证；另测写入失败、校验失败、非空目标保护、只写目标提示、复制取消、配置变化不中断、进程终止清理和删除拒绝后的提示与重试。未观察到崩溃日志；真机和各类第三方存储提供器未穷尽测试。


## 2026-11-28 · Libreplayer 2.2.2

- 补齐文件选择器期间发生进程重建的返回处理：先保存所选 URI，等待本地音频预检完成后启动复制，避免初始化竞态丢失保存操作。取消或预检失败时只清理经确认空白的目标，保留已有内容。
- 延续 2.2.1 的导出和分享能力，versionCode 84；包名、签名和 Room 30 保持兼容。

- 验证：35 项 JVM 测试通过。在 2.2.1 对照包复现文件选择器期间进程被回收后，返回停留在选择保存位置的情况；2.2.2 在同一进程重建场景下自动完成导出，输出 SHA-256 与源音频一致。覆盖安装 2.2.1 成功。
