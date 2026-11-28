# Anki Audio Player v0.1.0
独立 Android 播放器，通过 AnkiDroid API 读取本地牌组，用系统文件夹授权读取原始媒体。无网络权限，不修改复习数据。
## Build
GitHub Actions → Build APK → Artifacts → AnkiAudioPlayer-debug. 解压安装 app-debug.apk。
## 使用
安装标准包名的 AnkiDroid 并打开。读取牌组并授权 API，选择可访问的 collection.media 文件夹，多选牌组及权重，选择播放模式、重复次数和间隔后开始。Android 11+ 无法授权其他应用的 Android/data 私有目录；需共享目录（官方 Full 版支持）或同名媒体副本。更换 AnkiDroid 版本之前先同步及备份。每次开始重新读取牌组，当前队列不实时更新。锁屏与原声媒体播放仍需真机测试。
权重是笔记抽样比例，不是播放时长。按笔记去重，匹配 [sound:文件名]。不读取动态 TTS 或远程音频。
