# Anki Audio Player v0.1.1
独立 Android 播放器，通过 AnkiDroid API 读取本地牌组，用系统文件夹授权读取原始媒体。无网络权限，不修改复习数据。
## Build
GitHub Actions → Build APK → Artifacts → AnkiAudioPlayer-debug. 解压安装 app-debug.apk。
## 使用
安装标准包名的 AnkiDroid 并打开。读取牌组并授权 API，选择可访问的 collection.media 文件夹，多选牌组及权重，选择播放模式、重复次数和间隔后开始。Android 11+ 无法授权其他应用的 Android/data 私有目录；需共享目录（官方 Full 版支持）或同名媒体副本。更换 AnkiDroid 版本之前先同步及备份。每次开始重新读取牌组，当前队列不实时更新。锁屏与原声媒体播放仍需真机测试。
权重是卡片抽样比例，不是播放时长。按实际渲染的正面、背面顺序提取原声，排除可识别的 FrontSide 引用，保留明确重复的音频；重复设置作用于整张卡。顺序模式在新 API 按卡片 ID（创建顺序）循环，不代表 FSRS 排程。旧 API 按笔记 ID、模板序号排列。不读取动态 TTS、JavaScript 触发音频或远程音频。
