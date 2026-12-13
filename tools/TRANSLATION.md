# 日译中模块

## 应用内的行为

日语标题、来源标签及音轨名称只在显示时处理。原始元数据保留在 Work、Track 和 HentaiCard 中。列表、详情、播放器和设置共用 Settings.translateJapanese。内置声景不依赖模型。分类与分级继续由原始标题和来源标签决定。

日语识别会检查假名、部分日文汉字形式和可确认的常用词。JapaneseText 将编号、拉丁字母、常见的 CV 标注和分隔符与待译片段隔开。JapaneseTerms 处理采耳、声道、录制方式等术语，其他日语短句交给本地模型。遇到过长、无结果、异常重复、左右耳冲突或残留假名等情况时，界面保留相应的原文。机器翻译可能出错，尤其是纯汉字、专名、混合语言和有歧义的短语。

Compose 按需发起任务。TranslationCache 串行运行解码，最多缓存 480 个字符串，仅驻留在内存中。切回原文、锁定受限分区或销毁 ViewModel 后，旧任务不能写回缓存。推理过程会检查取消信号。翻译模块不需要联网、密钥、后台下载或额外的存储权限。

## 模型与许可证

使用 [shun89/opus-mt-ja-zh 的固定版本](https://huggingface.co/shun89/opus-mt-ja-zh/tree/0728b51b9be02330f7bce262a4d47f611fd3a2a4)。模型为 Apache License 2.0。安装包保留[出处及修改记录](../app/src/main/assets/licenses/ja-zh.txt)和[许可全文](../app/src/main/assets/licenses/Apache-2.0.txt)。

应用使用自行实现的 Kotlin 分词与 C++ 推理代码。导出时共享嵌入矩阵仅保存一次，各矩阵按行量化为有符号 8 位整数，比例、偏置与归一化参数保留浮点数。模型文件按小端序保存。词表按原始词元 ID 排列，分词器针对该固定词表实现。该格式只适用于此次模型的维度、权重布局、特殊词元和合并顺序。

## 压缩与加载

从 1.7.0 开始，Gradle 的 packJapaneseModel 将权重和词表无损压缩为 ja_zh.mymz 和 ja_zh.vocabz，再以 ZIP_STORED 方式存入 APK。权重使用 zlib 的 HUFFMAN_ONLY 策略，词表使用常规 zlib 压缩。保持独立的字节序列，后续升级可按 SHA-256 整项复用。压缩没有改变权重、词表或推理流程。

仅在首次需要模型推理时才解压。Android 8.1 及以上优先使用系统共享内存。Android 8.0 及共享内存分配失败时使用临时文件，打开后立即取消文件名，写完映射为只读缓冲区。此路径需要约 75 MiB 临时磁盘空间。两种路径都在交给本地解码器前检查解压长度，不保存第二份常驻模型。设备测试覆盖断网推理和临时映射的完整哈希。

## 构建与复现

常规 Android 构建直接使用仓库 app/src/main/model 下的 ja_zh.mym 与 ja_zh.vocab，无需 Python。NDK r28c 编译 arm64-v8a、armeabi-v7a、x86 和 x86_64 的静态 C++ 运行库版本。Gradle 的 checkJapaneseModel 在构建前校验资源的 SHA-256。请保留 .gitattributes 中的二进制规则，避免检出时转换词表换行符。

仅重新生成资源时才需要下列步骤。

1. 从上方固定版本取得 pytorch_model.bin、config.json 和 vocab.json，保存到工程外的同一目录。导出脚本核对三个原始文件的 SHA-256，并以 weights_only 模式读取权重。
2. 在独立的 Python 环境安装 NumPy 与 CPU 版 PyTorch。已验证 Python 3.13、NumPy 2.3.5 与 PyTorch 2.10.0+cpu。脚本使用 hashlib.file_digest，要求 Python 3.11 或以上。
3. 在仓库根目录执行以下命令，将两个路径替换为原始模型目录和临时输出目录。

~~~sh
python tools/pack_ja_zh.py /path/to/checkpoint /path/to/generated
~~~

4. 对照下表校验生成的文件。在完全一致时可复制到 app/src/main/model。若更改模型，还需同步检查分词、运行时维度、资产哈希及许可。

| 文件 | 字节数 | SHA-256 |
| --- | ---: | --- |
| ja_zh.mym | 78504288 | 62ffe15ac269883606c41787b725463b41888ecc724d7ed89a6883910144d654 |
| ja_zh.vocab | 554441 | ce0dba80f0f67194233c89152458c44457a8f4cb1d4af84bbdad35768c007dd0 |

## 验证

JapaneseTranslationTest 覆盖术语、分词、混合文本、原文回退、旧版设置、并发去重和缓存失效。JapaneseDeviceTest 用本地页面、虚构标题和静音 WAV，在 Android 上直接运行模型并验证原文切换、标签、左右声道、播放进度和锁定。设备测试使用调试包的专用模拟器，运行方法见[构建说明](../README.md#构建与验证)。
