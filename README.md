# Anki Audio Player
独立 Android 播放器，通过 AnkiDroid API 读取本地牌组，用系统文件夹授权读取原始媒体。无网络权限，不修改复习数据。
## Build
Download a signed APK from [GitHub Releases](https://github.com/Liuqiran/Ankiplayer/releases) once available. Maintainers can use GitHub Actions → Build APK → AnkiAudioPlayer-signed. Do not install an unsigned build.
## 使用
安装标准包名的 AnkiDroid 并打开。读取牌组并授权 API，选择可访问的 collection.media 文件夹，多选牌组及权重，选择播放模式、重复次数和间隔后开始。Android 11+ 无法授权其他应用的 Android/data 私有目录；需共享目录（官方 Full 版支持）或同名媒体副本。更换 AnkiDroid 版本之前先同步及备份。每次开始重新读取牌组，当前队列不实时更新。锁屏与原声媒体播放仍需真机测试。
权重是卡片抽样比例，不是播放时长。按实际渲染的正面、背面顺序提取原声，排除可识别的 FrontSide 引用，保留明确重复的音频；重复设置作用于整张卡。顺序模式在新 API 按卡片 ID（创建顺序）循环，不代表 FSRS 排程。旧 API 按笔记 ID、模板序号排列。支持下文所述兼容的卡片 TTS；不支持任意 JavaScript 触发音频或远程音频。

新版：按需搜索牌组（每次最多显示 50 项），自动保存选择、权重、筛选、顺序、重复次数和间隔。支持授权 AnkiDroid 父文件夹；本地共享存储按文件名生成媒体 URI，播放时检查实际文件，避免整库扫描。系统文件选择器本身的性能不受本应用控制。

复习队列模式：通过 AnkiDroid schedule API 查询每个选定牌组当前调度顺序（最多 1000 张/牌组），只循环当前队列的快照；不提交答案，也不推进 FSRS。队列受 Anki 的每日限额、学习/复习顺序及当前状态限制，多个牌组按选择顺序连接。旧 API 的筛选通过笔记及模板序号匹配。

0.1.3: ID-only queue, render current card on demand, TTS template directives using installed Android voices. Standard {{tts language:Field}} supports plain fields, conditional sections, speed and exact installed voice names; unresolved references are matched only when counts agree. Custom JS, complex filters, arbitrary AnkiDroid TTS settings and inline legacy TTS are not guaranteed. Media authorization optional for TTS-only playback.

0.1.4: persistent SQLite card audio instructions (up to 50,000 entries, 7-day disk TTL; note modification timestamps snapshotted when starting a new queue). In-session memory cache and up to 5 next card prefetch. Refresh card cache manually after template edits or resync/replacement. Media names are resolved against the currently authorized folder and missing files can be retried. TTS synthesized WAV cache keyed by text, language, engine, voice and speed; approx. 256 MiB LRU target, Android may reclaim it. Fallback to direct speech if file synthesis fails. Fixed previous/advance/resume referencing unresolved track metadata. No measured battery savings yet.

0.1.5: support rendered legacy `[anki:tts lang=fil_PH speed=1.0]...[/anki:tts]` blocks (including multiple substituted fields), in order with audio files. Avoid repeated FrontSide for the standard answer divider. Invalidate previous rendered-card cache on upgrade. Tested Tagalog front + English back with synthetic rendered content; actual AnkiDroid provider and system voice still require device testing.

0.1.7: recover literal TTS blocks from simple render output when safe, recognize lang= and text: options, retry with matching installed voices (including Filipino/Tagalog aliases), fall back to direct system TTS if WAV playback fails or synthesis stalls, and show TTS-specific errors. The rendered instruction cache is rebuilt automatically; settings and application ID are preserved. Uses the same Android default TTS engine, but exact AnkiDroid private per-deck voice preferences are not exposed by the provider. Device verification is still required.

## Release signing (owner only)

The old debug key was unavailable. The owner approved a one-time move to a permanent release key. Before uninstalling the old player, record its settings; AnkiDroid itself need not be uninstalled. After a successful new signed release, install it once and all later versions must use the same signing identity.

On a trusted Linux computer with JDK 17, OpenSSL and GitHub CLI, authenticate with `gh auth login`, clone the repository and run `bash scripts/setup-signing.sh`. The script creates the key locally, sets the repository secrets and public certificate fingerprint, refuses to overwrite an existing identity, and retains the backup outside the repository. Keep both backup files encrypted and offline. Do not share them in chat.

Run Build APK on main; after testing the signed APK, push a version tag matching versionName (for example v0.1.8) to create a GitHub Release automatically. F-Droid inclusion requires public source, an appropriate free software license, metadata, build review and, for cross-channel updates, verified reproducibility with the upstream signing certificate. Inclusion is not yet confirmed.
