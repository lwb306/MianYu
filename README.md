# 眠屿 ASMR 1.4.0

原生 Android 音频播放器，适用于 Android 8.0 及以上。使用 Kotlin、Compose、Media3、OkHttp 和 WorkManager。支持收藏、续播、下载、导出、睡眠定时和分区锁定。

## HentaiASMR 独立站点

从「首页 → 站点」或「我的 → HentaiASMR」进入。窄屏首页的入口可能只显示锁形或音频图标。与 R18 分区共用本次应用进程的成年确认。未确认时打开入口、粘贴分享或点返回都不会向该站发请求。只解锁 R18 不会自动读取站点。站点页右上角的锁或「我的 → 锁定 R18 分区」可同时锁定两处。重新锁定会结束站点浏览、停止受限播放、暂停站点下载并隐藏相应收藏、历史和下载记录。重新启动进程后需再次确认，已暂停的站点任务可在解锁后手动继续。

- **浏览与搜索**。按需读取最新 ASMR、中文、英语或女性向的公开列表。只有用户选择作品后才解析详情。可输入不超过 80 字的关键词、RJ、BJ、VJ、D_ 开头的作品编号或原站 HTTPS 作品链接，也可通过 Android 分享作品链接。搜索词在提交时发送到原站，应用不保存搜索历史。优先显示本机已有的分类列表，可手动刷新或按原站链接加载下一页。每个列表最多保留 30 页或 360 部去重后的作品。
- **分级与筛选**。筛选 ASMR 或明确触发音，排除普通谈话和环境音。作品未注明年龄分级时标为「分级未注明」，不会自动归为 R18。此站所有作品都须在成年确认后查看，不进入全年龄、R18、首页推荐或订阅搜索。解锁后，在收藏、历史和下载中可查看主动保存或播放过的站点作品。站点标记不能代替人工审核，元数据冲突或不符合筛选规则的作品会被排除。
- **播放与下载**。未下载的音轨可直接点「开始播放」或音轨名称在线播放。播放器只在内存中缓冲音频，点下载按钮才会保存音频文件。按原站播放器顺序读取音轨，支持单轨和全部下载、续播、拖动、切换和本地优先播放。有网络时可在详情中刷新音轨。应用按音轨身份核对已下载文件，避免曲目重排时播放其他文件。续传会核对返回范围和文件变更信息，无法安全续传时重新读取。请仅下载和导出有权保存的内容。应用锁不会隐藏已导出到其他位置的文件。
- **网络范围**。手机直连 hentaiasmr.moe 的公开页面，网页请求串行且至少间隔约 2.1 秒。每页最多读取 4 MiB，不批量下载详情，不执行网页脚本。解析播放器中明确给出的音轨，只接受指定路径的 cdn.hentaiasmr.moe、cdn-otome.hentaiasmr.moe 和部分旧作品使用的 raw.kiko-play-niptan.one。向旧音源发送来源站首页，限制路径与作品编号匹配。播放和下载均检查媒体类型、文件头及分段响应。遇到访问验证、限流或不支持的跳转会停止并提示，无法保证所有作品始终可用。更新服务器不参与抓取、转发或保存音频。

## 订阅音库与内置声景

推荐、全年龄、R18 和搜索只展示通过类型和分级检查的 ASMR。内置的 6 段环境声景移到「下载 → 内置声景」，可以离线收听和导出。主动收藏或播放过的内置声景也可从个人收藏和最近播放进入，不会混入 ASMR 推荐、分类或搜索。

- **推荐和全年龄**只显示明确分级为全年龄的 ASMR。即使已解锁 R18，推荐仍只显示全年龄音频。
- **R18** 仅供年满 18 岁的听众使用。确认年龄并选择该区后才加载其音源。可在「我的」里重新锁定，正在播放的受限音频随即停止。退出应用进程后再次打开需要重新确认。受限封面默认隐藏，锁定后收藏、下载、最近播放中均不显示相关作品。设备中已导出的音频由用户自行管理。
- **ASMR 分类**按可用内容显示采耳、敲击打字、摩擦刷麦、耳语轻声、无人声、触发音等，另有角色扮演及 R18 下的主题筛选。可在分类、搜索和收藏中筛选。作品可以属于多个分类，「全部」按作品去重。
- **隐藏试听**过滤 R18 分类和搜索中明确标注试听或预览的项目，收藏和下载保留。未标为试听的音频也可能是片段。
- **本机数据**升级时重新判断旧目录、收藏、进度和离线音轨。类型不符或证据不足的旧记录从各入口移出。不会自动删除已经下载的文件。解锁后可在「我的 → 设置 → 清理已移出的下载」查看占用量并确认清理。仅在存在这类记录时显示清理选项。已导出的文件不受影响。

## 订阅音库的收录依据

1. RSS 只用于接收录音的元数据和媒体链接。按单集标题和分类字段识别 ASMR 或明确触发音，如采耳、轻敲、刷麦、耳语。全角字母、简繁常见写法和部分英文、日文写法均可识别。只在频道名、简介、网址或推广关键词中提到 ASMR 不足以收录。只有「3D」「双耳」「助眠」「R18」等字样的作品也不会入库。
2. 优先排除访谈、聊天、电台、朗读、新闻、节目预告等播客内容，即使同时出现 ASMR 也会排除。普通自然环境音和白噪音不会仅凭 ASMR 标签入库。单集的关键词可用于识别排除项、年龄标记和主题。
3. 单独核对分级。全年龄需要 clean、no、false 或 0 等标记，并排除冲突的成人标记。R18 需要单集标题、标签或分级字段明确注明 R18、R-18、18+、18禁、成人限定等。频道 explicit 标志本身不能作为 R18 凭据。未知或相互矛盾的分级不入库。
4. 类型和分级过滤在每个源的数量限制之前进行。每个分区的每个订阅最多收录 60 条，按源交错排列并依照音频链接和作品 ID 去重。更新时如果同一作品的类型或分级发生变化，会停止不再符合收录条件的播放，暂停相应下载并从收藏、最近播放、离线列表中移出。
5. 规则根据发布方元数据判断，未对每一条音频进行人工听审。标题或分类标注不准确可能导致误收或漏收。作品数量、许可、是否包含广告和可用性由发布方决定。请仅保存有权使用的音频。

## 管理音源

「我的 → 设置」中可以分别选择「管理全年龄音源」和「管理 R18 音源」。每区可设置 1 至 8 个公开的 HTTPS RSS 2.0 订阅，每行一个。混合分级订阅可分别添加到两个分区。验证失败或整组没有符合条件的 ASMR 时保留原订阅。「恢复默认」需再次验证并保存。旧版自定义地址和更新偏好保留。

内置默认配置在 app/src/main/assets/sources.json。全年龄区有 3 个公开音源，R18 区有 2 个。只在初次缺少缓存、升级后首次重建对应分区、主动刷新或验证订阅时请求音库。应用没有定时抓取节目。更新服务器只托管安装包和清单。

每个 RSS 响应上限为 4 MiB，最多解析 1,000 条带支持音频的记录。媒体要求有音频类型和 HTTPS 链接，可用 MP3、M4A、AAC、OGG、Opus、FLAC 等格式。只允许公共 HTTPS 地址，拒绝内网和不安全跳转。个别订阅无法访问时只保留对应分区中通过验证的缓存。如旧版自定义源都是普通节目，升级后可能没有结果，可以在源管理页恢复默认。

## 版本提示

应用进入前台时检查更新。成功后 6 小时内不重复自动检查，同一进程请求失败后 10 分钟内不自动重试。「我的 → 设置 → 检查版本更新」立即检查。「自动检查新版本」开关只控制版本检查。高版本出现时可选「稍后」或「下载更新」。确认下载后核验大小、SHA-256、包名、版本号、版本名称和 Android 签名。通过后由系统安装器请求确认。用户可取消下载，不会静默安装。

默认地址为 https://frp-cat.com:22297/updates-android/mianyu/ 。只发布已签名的 APK 和相应渠道的版本清单。更新客户端仅在该主机和端口使用经过 SSH 核对的公开 TLS 证书与公钥绑定，保留 HTTPS 主机名校验，禁止更新重定向。其他 RSS 与媒体请求使用系统信任库。普通浏览器可能不信任服务器的自签证书。首次安装请使用交付的本地 APK，无需给系统添加根证书。后续若更换证书或域名，应在旧端点可用时先发布迁移版本。证书在 app/src/main/res/raw/mianyu_updates.pem，更新核对用例见 UpdateTrustTest.kt。

| 渠道 | 应用 ID | 安装与更新 |
| --- | --- | --- |
| 预览版 | cn.mianyu.asmr.preview | 当前公开更新渠道。可从 1.1.1、1.2.0 和 1.3.0 预览版覆盖升级。用独立密钥签名，可与旧正式版并存。两者不共享数据。 |
| 正式版 | cn.mianyu.asmr | 需用 1.0.0 原私钥签名后发布。未签名产物不能安装。旧版没有新版本检查模块，升级到本版需先手动安装一次。 |
| 调试版 | cn.mianyu.asmr.debug | 用于测试，默认关闭自动版本检查。 |

预览版清单为 update-cn.mianyu.asmr.preview.json。正式版使用独立的 update-cn.mianyu.asmr.json。未发布的渠道不会获得其他渠道的安装包。应用不包含私钥、SSH 信息或云端访问口令。

## 构建与验证

使用 JDK 17、Android SDK 35 和 Build Tools 35.0.0。设置 JAVA_HOME 与 ANDROID_HOME。Gradle Wrapper 固定为 8.11.1。Windows 在本目录使用以下命令。

~~~powershell
.\gradlew.bat testDebugUnitTest testReleaseUnitTest assembleDebug assembleDebugAndroidTest assemblePreview assembleRelease lintDebug lintRelease
python -m unittest discover -s server -v
~~~

Mac 或 Linux 用 ./gradlew 代替 .\gradlew.bat。首次构建需联网获取依赖。调试版设备测试在独立的模拟器运行，使用本地构造的混合分级 RSS、站点列表与播放器页面、静音 WAV 测试流和内置音频，执行 connectedDebugAndroidTest 会修改调试包的收藏、播放记录、设置和下载。已交付的声景可直接使用，tools/render_soundscapes.py 为可选的重新生成工具。

## 发布应用更新

每次发布先递增 app/build.gradle 的 versionCode 并修改 versionName。当前版本代码是 6。重新构建、签名、测试后，才执行上传。部署脚本只向独立子目录传输已签名 APK 和 JSON，不上传源码、签名备份、音频和测试记录。用户在下次版本检查时收到提示。服务器不会自动编译新版本。

预览签名脚本使用 Windows DPAPI。将初次预览版交付的 preview.dpapi 放在工程外，保留创建它的 Windows 用户配置。备份不可在其他账户直接使用。不要把它随源码或 APK 分发。脚本的 -Create 只用于全新身份，已有渠道更新不能重新创建签名。不要将密码粘贴到命令或聊天中。

以下为发布示例。请将 update-host、服务器目录及更新地址替换成实际配置，确保更新地址与所构建的客户端一致。

~~~powershell
.\gradlew.bat assemblePreview
.\tools\sign-preview.ps1 -Backup 'D:\private\preview.dpapi' -Unsigned '.\app\build\outputs\apk\preview\app-preview-unsigned.apk' -Output '.\next-preview.apk'
python server/upload.py next-preview.apk --root .\staging --host update-host --directory D:/www/updates-android/mianyu --base https://updates.example.org/updates-android/mianyu/ --build-tools "$env:ANDROID_HOME\build-tools\35.0.0" --notes "填写本次实际改动"
~~~

发布主机需要 Python 3.10+、Windows OpenSSH 和已验证主机密钥的 SSH 别名 update-host。先在本地用 server/publish.py 检查 APK 签名证书、对齐、包名和版本。server/upload.py 会调用同一检查，再向已存在的独立目录上传，逐个核对远端文件哈希，外网回读 APK 成功后才原子替换清单。禁止降低版本或同一版本号替换内容。发布工具的首个参数可换成原密钥签名的正式版。每次妥善保存对应版本的 R8 mapping.txt 以供崩溃排查。

正式版签名示例在工程根目录运行，替换私钥路径并在交互提示输入口令。

~~~powershell
.\gradlew.bat assembleRelease
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" sign --ks "D:\private\MianYu-backup.p12" --ks-key-alias mianyu --out .\next-release.apk .\app\build\outputs\apk\release\app-release-unsigned.apk
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose --print-certs .\next-release.apk
~~~

原签名证书的 SHA-256 为 012b3dd09dc06aea23e49c8d6b537f1c6407d65c40e4d46675fd3772e4e81a3f。预览签名证书的 SHA-256 为 1264cb97cf8ddd90930f233f7771a8ac73911a7678ffa3c51097bcd7802250e9。签名与服务器 TLS 证书用途不同。用错误身份签名会导致现有用户无法覆盖安装。

默认订阅在 app/src/main/assets/sources.json。核心源代码在 app/src/main/java/cn/mianyu/asmr。data/Source.kt 负责 RSS 解析，data/Asmr.kt 筛选声音类型及排除节目，data/Classification.kt 识别单集分级和主题，data/CatalogSync.kt 独立刷新两个分区，data/Updates.kt 处理版本检查与校验，data/AudioTransfer.kt 实现断点续传。HentaiBrowser.kt 管理站点访问、分页和缓存，ui/HentaiPage.kt 提供独立入口界面，data/HentaiLinks.kt、data/HentaiParser.kt 和 data/HentaiSource.kt 分别负责站点链接规则、页面解析和受限网络请求。HentaiDeviceTest.kt 通过本地样本验证访问确认、下载、播放、音轨重排、断网与锁定。第三方许可保留在 app/src/main/assets/licenses。
