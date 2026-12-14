# 眠屿 ASMR 1.7.1

原生 Android 音频播放器，适用于 Android 8.0 及以上。使用 Kotlin、Compose、Media3、OkHttp 和 WorkManager。支持收藏、续播、下载、导出、睡眠定时和分区锁定。

## 下载安装

**[从 GitHub Releases 获取最新签名 APK](https://github.com/lwb306/MianYu/releases/latest)**

1. 首次安装或使用 1.7.0 及更早的预览版时，在最新版的 Assets 中选择以 `cn.mianyu.asmr.preview-` 开头、以 `.apk` 结尾的文件。
2. 打开 APK，按 Android 提示安装。直接覆盖可以保留原来的收藏、下载和设置。请勿先卸载。
3. 从 1.7.1 起，应用直接向 GitHub 检查后续更新。旧版的更新地址已停用，需要先手动升级一次。

[历史安装包](https://github.com/lwb306/MianYu/releases/tag/archive-1.1.1-1.7.0)只用于归档。更新时请选择最新版。

## 增量更新与安装包大小

首次安装仍包含完整日译中模型、词表和 6 段内置声景。模型改为无损压缩，解压后与 1.6.1 的模型和词表逐字节相同。无需联网补齐资源。

- **以后升级**。打开「我的 → 设置 → 检查版本更新」，先看「本次下载」的大小。确认后从已安装应用复用相同的大文件，只向服务器请求缺少的片段。即使跳过中间版本也可以匹配。未变的离线模型、词表、声景、插图和本地库均可复用。实际流量取决于新版本的改动。
- **中断后继续**。点「暂停下载」或断网后，重新检查更新可接着下载。若已下载完成但取消了系统安装，下次检查时可直接继续安装。系统清理缓存后，应用会按现有文件重新计算下载大小。
- **完整包与空间**。旧格式清单、没有可复用内容时会提前显示完整下载量。服务器不支持分段时会停止并提示。可重试，或手动选择「改用完整包」再确认下载。即使只传输少量差异，本机也需要临时保存一份完整 APK，并为系统安装留出空间。新版本启动时清理旧更新缓存。

## 1.6.1 单轨播放修复

部分作品的公开 MP3 曾被误判为「作品页没有可用的公开音轨」，本版已修复。升级后从列表或排行榜重新打开作品，点「开始播放」即可在线收听。若从收藏或历史打开的是旧详情，可点「刷新音轨」。无需清空收藏、卸载应用或预先下载。

- 解析文件名时先移除扩展名，再完整核对作品编号。支持 `RJ123.mp3` 和 `RJ123-1.m4a` 等命名，编号中的前导零仍参与比对。
- 兼容两种旧播放器地址。`cdn3` 的单轨文件名必须匹配作品编号，`cdn16` 的数字文件名必须匹配正文的文章编号。两者仅接受指定目录下的直链，播放和下载时再次核对。
- 若没有找到公开音轨，或地址不受支持、编号不符，应用会分别提示。原站下架、限流或要求验证时仍可能无法播放。

## HentaiASMR 排行榜

进入「HentaiASMR」并确认成年，点「最新 ASMR」旁的「排行榜」。首次打开显示本周人气。点榜名旁的下箭头或再点一次「排行榜」切换栏目。已选择的作品仍使用原有的详情、日语翻译与播放功能。

| 应用栏目 | 原站来源 |
| --- | --- |
| 本周人气 | [今週の人気](https://hentaiasmr.moe/%E4%BB%8A%E9%80%B1%E4%BA%BA%E6%B0%97%E3%81%AE) |
| 站点热门 | [全站热门](https://hentaiasmr.moe/?filter=popular) |
| 全站浏览 | [按全站浏览量排列](https://hentaiasmr.moe/?filter=most-viewed) |
| ASMR 浏览 | [按 ASMR 分类浏览量排列](https://hentaiasmr.moe/category/asmr?filter=most-viewed) |
| 长音频 | [原站「最长」栏目](https://hentaiasmr.moe/?filter=longest) |

名次按原站作品在列表中的位置计算。筛选或去重会留下空缺，翻页时沿用原站顺序。浏览量取自原站卡片，统计周期由站点决定。热门榜的具体算法由站点决定。长音频沿用原站顺序，时长可能不严格递减。

每个榜单单独保存在应用私有目录。重新进入榜单时，若上次读取首页已超过一小时，应用会尝试更新。点右上角刷新可随时重读。读取失败时会提示原因并保留之前的列表。只有进入榜单或主动检查连接时才请求相应的榜单数据。

周榜页面已内嵌各页的列表。应用读取这些静态条目，再按榜单上的公开条目编号向同站查询分类和标签。每批最多 100 个编号，返回数据上限 1 MiB，周榜最多解析 360 条。应用只用编号和作品链接都匹配的记录做筛选。浏览榜单不会逐个请求详情、封面或音轨，也不向更新服务器发送任何榜单信息。

## 日语作品翻译

日语作品默认显示中文。站点列表、含日语的作品详情、播放器和播放列表都可以点「原文」核对，再点「译文」切回中文。也可从「我的 → 设置 → 收听偏好 → 日语翻译」切换。所有页面共用并记住这个选择，切换时继续播放当前音轨。

- 翻译标题、日语标签和音轨名称。详情页将来源标签与应用分类分开显示，标签较多时可左右滑动。收藏、最近播放和下载页也沿用所选语言。简介、音频内容和作者信息保持原样。
- 安装包内置完整日译中模型与 ASMR 术语表。模型权重压缩后约 59.5 MiB，展开后约 74.9 MiB。翻译在设备本地运行，不把文字提交给翻译服务，安装后无需另下模型。读取在线音库和在线播放仍需要网络。已保存的作品信息可以离线翻译。
- 译文仅供参考。初次计算期间先显示原文，无法识别或译出的部分保留原文。纯汉字、专名、缩写和长句可能漏译或误译。编号、媒体链接、搜索、分级、分类、播放记录和导出文件名沿用原始数据。重新锁定或切换到原文时清除内存中的翻译缓存。
- [模型来源、许可证和构建方法](tools/TRANSLATION.md)

## HentaiASMR 独立站点

从「首页 → 站点」或「我的 → HentaiASMR」进入。窄屏首页的入口可能只显示锁形或音频图标。与 R18 分区共用本次应用进程的成年确认。未确认时打开入口、粘贴分享或点返回都不会向该站发请求。只解锁 R18 不会自动读取站点。站点页右上角的锁或「我的 → 锁定 R18 分区」可同时锁定两处。重新锁定会结束站点浏览、停止受限播放、暂停站点下载并隐藏相应收藏、历史和下载记录。重新启动进程后需再次确认，已暂停的站点任务可在解锁后手动继续。

- **浏览与搜索**。按需读取最新 ASMR、中文、英语或女性向的公开列表。只有用户选择作品后才解析详情。可输入不超过 80 字的关键词、RJ、BJ、VJ、D_ 开头的作品编号或原站 HTTPS 作品链接，也可通过 Android 分享作品链接。搜索词在提交时发送到原站，应用不保存搜索历史。优先显示本机已有的分类列表，可手动刷新或按原站链接加载下一页。每个列表最多保留 30 页或 360 部去重后的作品。
- **分级与筛选**。筛选 ASMR 或明确触发音，排除普通谈话和环境音。作品未注明年龄分级时标为「分级未注明」，不会自动归为 R18。此站所有作品都须在成年确认后查看，不进入全年龄、R18、首页推荐或订阅搜索。解锁后，在收藏、历史和下载中可查看主动保存或播放过的站点作品。站点标记不能代替人工审核，元数据冲突或不符合筛选规则的作品会被排除。
- **播放与下载**。未下载的音轨可直接点「开始播放」或音轨名称在线播放。播放器只在内存中缓冲音频，点下载按钮才会保存音频文件。按原站播放器顺序读取音轨，支持单轨和全部下载、续播、拖动、切换和本地优先播放。有网络时可在详情中刷新音轨。应用按音轨身份核对已下载文件，避免曲目重排时播放其他文件。续传会核对返回范围和文件变更信息，无法安全续传时重新读取。请仅下载和导出有权保存的内容。应用锁不会隐藏已导出到其他位置的文件。
- **网络范围**。手机直连 hentaiasmr.moe 的公开页面，网页请求串行且至少间隔约 2.1 秒。每页最多读取 4 MiB，不批量下载详情，不执行网页脚本。解析播放器中明确给出的音轨，只接受指定路径的 cdn.hentaiasmr.moe、cdn-otome.hentaiasmr.moe、cdn3.hentaiasmr.moe、cdn16.hentaiasmr.moe 和部分旧作品使用的 raw.kiko-play-niptan.one。向 raw.kiko-play-niptan.one 发送来源站首页，限制路径与作品编号匹配。播放和下载均检查媒体类型、文件头及分段响应。遇到访问验证、限流或不支持的跳转会停止并提示，无法保证所有作品始终可用。更新服务器不参与抓取、转发或保存音频。

### 连接问题排查

在站点页点右上角的网络图标，或点报错下方的「检查连接」，然后点「开始检查」。检查读取当前分类或榜单的第一页，周榜会同时核对榜单上的公开作品分类。不会发送搜索词、打开作品详情或下载音频。若列表已恢复且原先没有列表，就直接显示新列表。列表可用时，某个作品的分级、音轨地址或音频服务器仍可能单独出错。请留意提示中的出错步骤。

- 域名解析或连接失败时，请核对应用联网权限和系统 DNS 设置，或切换 Wi-Fi 与移动网络。浏览器正常但眠屿报错时，可检查系统 VPN 的分应用设置是否包含当前安装的眠屿。预览版包名为 cn.mianyu.asmr.preview。仅在浏览器内配置的代理或 DNS 不会自动用于其他应用。
- 证书错误时请先检查设备时间。遇到站点验证或访问限制时，可主动选择「用浏览器检查」对比同一网络的情况。应用不会导入浏览器的登录信息。遇到限流请稍后再试。
- 1.4.1 调整了站点的双栈地址尝试顺序，支持标准 NAT64 前缀下的公网地址。仅在系统 VPN 已连接、固定站点或音频域名只返回 198.18.0.0/15 虚拟地址时，才允许使用这些地址。保留 HTTPS 证书校验。普通订阅和版本更新不使用此策略。页面连接意外中断时，最多额外重试一次。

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

应用进入前台时检查更新。成功后 6 小时内不重复自动检查，同一进程请求失败后 10 分钟内不自动重试。「我的 → 设置 → 检查版本更新」立即检查。「自动检查新版本」开关只控制版本检查。高版本出现时可选「稍后」或「下载更新」。确认下载后核验大小、SHA-256、包名、版本号、版本名称和 Android 签名。通过后由系统安装器请求确认。用户可暂停下载，不会静默安装。

版本清单位于 [GitHub Releases 的最新预览版附件](https://github.com/lwb306/MianYu/releases/latest/download/update-cn.mianyu.asmr.preview.json)。下载 APK 时，客户端根据版本名称固定到 `v<versionName>` 标签，后续发布不会改变正在下载的文件。应用使用系统 HTTPS 验证，只接受本仓库的版本路径和 GitHub 为本仓库生成的临时附件地址。临时地址仅在内存中短时复用，失效后可重新获取。无需 GitHub 登录或导入证书。自定义更新目录仍然禁止重定向。

| 渠道 | 应用 ID | 安装与更新 |
| --- | --- | --- |
| 预览版 | cn.mianyu.asmr.preview | 当前公开更新渠道。可从 1.1.1 至 1.7.0 的预览版手动覆盖升级。用独立密钥签名，可与旧正式版并存。两者不共享数据。 |
| 正式版 | cn.mianyu.asmr | 需用 1.0.0 原私钥签名后发布。未签名产物不能安装。旧版没有新版本检查模块，升级到本版需先手动安装一次。 |
| 调试版 | cn.mianyu.asmr.debug | 用于测试，默认关闭自动版本检查。 |

预览版清单为 update-cn.mianyu.asmr.preview.json。正式版使用独立的 update-cn.mianyu.asmr.json。未发布的渠道不会获得其他渠道的安装包。应用不包含私钥、SSH 信息或云端访问口令。

## 构建与验证

使用 JDK 17、Android SDK 35、Build Tools 35.0.0 和 NDK r28c（28.2.13676358）。设置 JAVA_HOME 与 ANDROID_HOME。NDK 可通过 SDK Manager 安装，放在其他目录时可在 Gradle 命令中加上 -PmianyuNdk=绝对路径。Gradle Wrapper 固定为 8.11.1。Windows 在本目录使用以下命令。

~~~powershell
.\gradlew.bat testDebugUnitTest testReleaseUnitTest assembleDebug assembleDebugAndroidTest assemblePreview assembleRelease lintDebug lintRelease
python -m unittest discover -s server -v
~~~

Mac 或 Linux 用 ./gradlew 代替 .\gradlew.bat。首次构建需联网获取依赖。调试版设备测试在独立的模拟器运行，使用本地构造的混合分级 RSS、站点列表、榜单与播放器页面、静音 WAV 测试流和内置音频，执行 connectedDebugAndroidTest 会修改调试包的收藏、播放记录、设置和下载。已交付的声景可直接使用，tools/render_soundscapes.py 为可选的重新生成工具。

## 发布应用更新

当前版本代码为 13。发布下一个预览版时先提高 `app/build.gradle` 的 `versionCode` 和 `versionName`，提交并推送经过测试的源码。保留独立的签名备份和对应版本的 R8 映射。不要将密钥、签名备份或访问凭据放入仓库和 Release 附件。

预览签名脚本使用 Windows DPAPI。将初次预览版交付的 preview.dpapi 放在工程外，保留创建它的 Windows 用户配置。备份不可在其他账户直接使用。不要把它随源码或 APK 分发。脚本的 -Create 只用于全新身份，已有渠道更新不能重新创建签名。不要将密码粘贴到命令或聊天中。

### 发布到 GitHub Releases

以下示例使用 PowerShell、Python 3.10+ 和已登录的 [GitHub CLI](https://cli.github.com/manual/gh_release_create)。在目标提交的干净工作目录中执行。先创建草稿，并核对上传结果。每个版本的 APK 文件名、版本标签和清单由签名产物决定，不能重用已有版本号。

~~~powershell
$ErrorActionPreference = 'Stop'
$repo = 'lwb306/MianYu'
$notes = '填写本次实际改动'
.\gradlew.bat assemblePreview
if ($LASTEXITCODE) { throw 'Build failed' }
.\tools\sign-preview.ps1 -Backup 'D:\private\preview.dpapi' -Unsigned '.\app\build\outputs\apk\preview\app-preview-unsigned.apk' -Output '.\next-preview.apk'
python server/publish.py next-preview.apk --root .\staging --notes $notes
if ($LASTEXITCODE) { throw 'APK verification failed' }
$meta = '.\staging\public\update-cn.mianyu.asmr.preview.json'
$m = Get-Content -Raw -Encoding utf8 -LiteralPath $meta | ConvertFrom-Json
$asset = Join-Path '.\staging\public' $m.file
$tag = 'v' + $m.versionName
$head = git rev-parse HEAD
if ($LASTEXITCODE -or $head -notmatch '^[0-9a-f]{40}$') { throw 'Missing commit' }
gh release create $tag $asset $meta --repo $repo --target $head --draft --title "眠屿 $($m.versionName)" --notes $notes
if ($LASTEXITCODE) { throw 'Check the draft before continuing' }
$remote = gh release view $tag --repo $repo --json assets,isDraft | ConvertFrom-Json
if (!$remote.isDraft -or $remote.assets.Count -ne 2) { throw 'Unexpected draft contents' }
foreach ($path in @($asset,$meta)) {
    $name = Split-Path $path -Leaf
    $sha = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    $match = @($remote.assets | Where-Object { $_.name -ceq $name -and $_.digest -ceq "sha256:$sha" })
    if ($match.Count -ne 1) { throw "Check GitHub digest for $name" }
}
gh release edit $tag --repo $repo --draft=false --latest
if ($LASTEXITCODE) { throw 'Check the release on GitHub' }
python server/verify_github.py $meta
~~~

本仓库的 Latest 指向公开预览渠道。历史归档不设为 Latest。发布前始终比较线上版本代码，只有新版本才可设为 Latest。发布后使用匿名 HTTPS 回读当前清单、签名 APK 和分段响应。更新有误时将 Latest 恢复到上一份经过验证的 GitHub 发布记录，修正后递增版本号重新发布。

如果自行托管，构建时可使用 `-PmianyuUpdateUrl=https://updates.example.org/mianyu/` 指定独立 HTTPS 目录。`server/upload.py` 仅供采用系统信任证书的 Windows 自托管环境使用。当前预览渠道完全使用 GitHub Releases。

### 增量发布原理

`server/publish.py` 在签名、对齐和渠道校验之后分析最终 APK。清单的可选 `reuse` 数组记录可直接复用的 ZIP 条目名、签名包内数据的字节偏移、长度和 SHA-256。只采用 `assets/`、`lib/`、`res/` 下至少 64 KiB 的 ZIP_STORED 条目，优先保留最大的 48 项，整份清单限制为 16 KiB，兼容旧客户端。保持构建工具链、模型打包参数及资源路径稳定，可以提高跨版本复用率。

GitHub Releases 只需要保存完整的签名 APK 和对应清单。增量下载使用 HTTPS 单区间 `Range` 请求和精确的 `206 Content-Range` 响应。复用本机资源时无需生成逐版本补丁。若网络代理不支持分段，可由用户明确切换到完整下载。

应用只在发现更高版本后读取本机 APK。校验匹配条目的路径、大小和 SHA-256，在本机计算缺少的字节范围。更新缓存以目标版本和完整 SHA-256 隔离。应用按目标偏移顺序写入临时文件，拼入命中的条目和下载片段，最后重新核验完整 APK 和签名再交给 Android。更新服务器只收到清单与 APK 请求，不接收设备上的音频或使用记录。

### 正式版签名

在工程根目录运行，替换私钥路径并在交互提示输入口令。

~~~powershell
.\gradlew.bat assembleRelease
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" sign --ks "D:\private\MianYu-backup.p12" --ks-key-alias mianyu --out .\next-release.apk .\app\build\outputs\apk\release\app-release-unsigned.apk
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose --print-certs .\next-release.apk
~~~

原签名证书的 SHA-256 为 012b3dd09dc06aea23e49c8d6b537f1c6407d65c40e4d46675fd3772e4e81a3f。预览签名证书的 SHA-256 为 1264cb97cf8ddd90930f233f7771a8ac73911a7678ffa3c51097bcd7802250e9。签名与服务器 TLS 证书用途不同。用错误身份签名会导致现有用户无法覆盖安装。

默认订阅在 app/src/main/assets/sources.json。核心源代码在 app/src/main/java/cn/mianyu/asmr。data/Source.kt 负责 RSS 解析，data/Asmr.kt 筛选声音类型及排除节目，data/Classification.kt 识别单集分级和主题，data/CatalogSync.kt 独立刷新两个分区，data/Updates.kt 处理版本检查与校验，data/UpdateOrigin.kt 限定更新请求和临时下载链接，data/ApkTransfer.kt 负责增量重建和升级续传，data/AudioTransfer.kt 实现音频断点续传。HentaiBrowser.kt 管理站点访问、分页和缓存，ui/HentaiPage.kt 提供独立入口界面，data/HentaiLinks.kt、data/HentaiParser.kt 和 data/HentaiSource.kt 分别负责站点链接规则、页面解析和受限网络请求。data/HentaiNetwork.kt 处理站点专用地址过滤和异常提示。HentaiDeviceTest.kt 通过本地样本验证访问确认、下载、播放、音轨重排、断网与锁定。第三方许可保留在 app/src/main/assets/licenses。
