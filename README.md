# 离线背单词（offline-vocab-app）

一个面向个人的 Android 离线背单词 App：**Kotlin + Jetpack Compose + Room + FSRS-6 + ECDICT**。
核心学习闭环（选书 → 学新词 → 复习 → 词表 → 生词本/笔记 → 查词 → 备份/恢复）完全离线可用；联网仅作为可选的查词增强（当前版本默认不启用在线数据源，App 不会发起任何网络请求）。

- 包名：`com.personal.offlinevocab` ｜ 版本：`0.1.0`（versionCode 1）
- 最低系统：Android 7.0（API 24）｜ targetSdk 36 ｜ compileSdk 37 ｜ ABI `arm64-v8a`
- 已构建安装包不随仓库提交，请到 GitHub 的 [Releases](https://github.com/sakling-m/offline-vocab-app/releases) 页面下载 `app-debug.apk`（debug 签名，22,986,904 字节，SHA-256 `5d1bc46d7340d1e7cd4dbecc423cfd5725ebc81db66e6233f416671873b061b6`）；也可以按下方「构建与运行」自行构建。
  ```bash
  adb install -r app-debug.apk
  ```

## 界面截图（iQOO 13 · Android 17 真机）

| 首页 | 学习 · 新词 | 学习 · 小结 | 复习 |
|---|---|---|---|
| ![首页](docs/screenshots/01-home.jpg) | ![学习](docs/screenshots/02-learn.jpg) | ![小结](docs/screenshots/03-learn-summary.jpg) | ![复习](docs/screenshots/04-review.jpg) |
| **词表 · 浏览** | **词表 · 听音模式** | **查词中心** | **单词详情** |
| ![词表](docs/screenshots/05-wordlist.jpg) | ![听音](docs/screenshots/06-listen.jpg) | ![查词](docs/screenshots/07-lookup.jpg) | ![详情](docs/screenshots/08-word-detail.jpg) |
| **词典管理** | **设置（深色主题）** | **关于与数据许可** | |
| ![词典管理](docs/screenshots/09-dict-manage.jpg) | ![设置](docs/screenshots/10-settings-dark.jpg) | ![关于](docs/screenshots/11-about.jpg) | |

## 功能

### 学习与复习
- 学习以 4 词为一组；三档自评（**认识 / 模糊 / 忘记了**，可先「看答案」），连对闸门（3 或 4 次，可设置）。
- 题型：看词选义 / 听音选词（系统 TTS 可用时）/ 无提示拼写终关；答错清零并隔位重现；组末小结与结算落库；中途退出不保存。
- 复习：到期队列按 FSRS 排期，三档评价 + 「很简单」；模糊/忘记后追加「拼写验证卡」（只记练习结果，不改变 FSRS 排期与今日复习统计）；支持标熟 / 恢复学习。
- 每日新词数、每日复习上限、自动毕业阈值等均可设置。

### 词书与导入
- 内置 8 本词书（中考 / 高考 / 四级 / 六级 / 考研 / 托福 / 雅思 / GRE，来自 ECDICT 词表，共 14,930 词）+ 生词本虚拟词书。
- 自定义词书导入：TXT / CSV / TSV / 粘贴，识别率预览，ECDICT 未收录词保留导入释义（上限 5000 词）。
- `tools/migrate/bbdc_export_to_txt.py`：把「不背单词」个人生词本导出文件（takeout CSV 或 bbdc-mcp JSON）一次性转换为 App 可导入的 TXT（仅本地格式转换，不含账号凭据、不做同步）。

### 词表
- 浏览 / 听音 / 筛选 / 拼写四模式共用同一份词表。
- 听音：自动逐词、间隔 2/4/6 秒、顺序 / 循环 / 随机、保持屏幕常亮；退出或切后台即停止。

### 查词中心
- 完全离线的本地查询：ECDICT 精确 → 词形还原 → 已启用的扩展词典（按排序）→ 无结果时给出前缀建议与拼写相近词。
- 词典管理：导入灵格斯 TXT 源格式词典（编码自动识别、预览、同名跳过 / 覆盖、启用 / 禁用、排序、删除）。
- 结果卡片并排展示、发音、收藏、加入 / 移出生词本、写笔记、查看详情；查词历史 / 收藏。
- 跨 App 查词：`ACTION_PROCESS_TEXT` 独立查词页（在其他 App 选中英文后是否出现「查词」取决于系统 / ROM 的文本选择菜单；已确认系统会解析到本应用的入口 Activity）。
- 在线查词：适配器与缓存接口已就绪，但**默认禁用**（`OnlineLookupDependencies.createDefault()`），当前版本不会发出任何网络请求，也不显示在线入口。

### 其他
- 单词详情：音标、释义、词形变化、词根词缀、同根 / 相关词、所属词书、加入 / 移出生词本、标熟 / 恢复学习、笔记、发音。
- 设置：主题（浅色 / 深色 / 跟随系统）、四档字号、五种系统字体、语速、听音间隔 / 常亮等，修改即时生效并持久化。
- 备份与恢复（JSON v3）：经系统文件选择器（SAF）导出 / 导入，支持合并 / 替换两种模式与预检、旧版本拒绝；包含学习状态、复习日志、每日统计、生词本、笔记、自定义词书与未收录词、设置、查词历史 / 收藏与扩展词典元数据；**不包含**扩展词典正文与在线缓存。

## 构建与运行

环境要求：
- JDK 17 及以上（开发与验证使用 JDK 25），设置环境变量 `JAVA_HOME`
- Android SDK：platform `android-37.2`（compileSdk 37）、build-tools 37
- 首次构建需联网下载 Gradle 发行版与依赖（Gradle wrapper 使用腾讯云镜像，仓库配置含阿里云镜像）

```bash
# 1) 指定 Android SDK：在工程根目录创建 local.properties（已被 .gitignore 忽略）
#    sdk.dir=/path/to/Android/Sdk        # 也可用 ANDROID_HOME 环境变量，或用 Android Studio 直接打开本目录
# 2) 构建 debug APK（Windows 下用 gradlew.bat）
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
# 3) 安装到设备 / 模拟器
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 测试

```bash
./gradlew :app:testDebugUnitTest --console=plain
```

- 全部在电脑 JVM 上运行（Robolectric 4.18.1 + Compose UI Test），不需要真机 / 模拟器。
- 当前共 **103 个测试类 / 759 项测试**，其中端到端集成测试 5 类 18 项（`app/src/test/java/com/personal/offlinevocab/integration/`）。
- 首次运行 Robolectric 会下载 `android-all-instrumented`（`app/build.gradle.kts` 中已配置阿里云镜像）。
- 完整验收命令：`./gradlew :app:testDebugUnitTest :app:assembleDebug --rerun-tasks --no-build-cache --console=plain`

## 目录结构

```
app/
  src/main/java/com/personal/offlinevocab/
    core/        # 基础设施：Room 数据库 / 迁移、仓库实现、FSRS 调度、词典导入、TTS、网络（默认禁用）
    feature/     # 业务页面：home / library / learn / review / word / lookup / wordlist / settings ...
    ui/          # 根界面与导航（AppRoot）、主题（Liquid Glass）、通用组件
  src/main/assets/dict/dict.db   # 随包内置的 ECDICT 词典库（14,930 词 / 8 本词书，首启导入应用数据库）
  src/test/                      # 单元测试 + Robolectric / Compose 测试 + 集成测试
  schemas/                       # Room 导出的 schema
docs/
  USER_GUIDE.md                  # 使用说明与备份 / 恢复说明
  PUBLIC_API_INDEX.md            # 公共接口索引（模块边界与契约）
  screenshots/                   # README 截图（真机截图压缩）
tools/
  data-pipeline/                 # 由 ECDICT 构建 / 校验 dict.db 的脚本（含 ECDICT LICENSE）
  migrate/                       # 「不背单词」个人生词本 TXT 转换脚本
```

### 重新生成 `dict.db`（可选）

```bash
python -I tools/data-pipeline/build_dict.py <ecdict.csv> app/src/main/assets/dict/dict.db report.json \
  --wordroot <wordroot.txt> --license <ECDICT LICENSE>
python -I tools/data-pipeline/validate_dict.py app/src/main/assets/dict/dict.db
```

## 权限与隐私

- 源码 `AndroidManifest.xml` 仅声明 `INTERNET` 与 `ACCESS_NETWORK_STATE`（为可选的在线查词预留），以及 `LookupProcessTextActivity` 的 `ACTION_PROCESS_TEXT` 入口；**不申请**存储、无障碍、悬浮窗、通知等权限。APK 合并清单另有 AndroidX Core 自动生成的 signature 级自权限 `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`。
- 在 Android 17（API 37）真机上，`dumpsys package` 会多出一项平台对 targetSdk 36 应用自动注入的 `ACCESS_LOCAL_NETWORK`（不在 APK 清单中）。
- 全部数据保存在应用私有目录（Room 数据库 `vocab.db`）；不登录、不上传、无统计埋点、无云同步。备份导出 / 导入与各类文件导入均经系统文件选择器（SAF）。

## 已知限制（v0.1.0）

- 没有独立的欢迎 / 引导向导页（首启仅词典导入进度页 → 首页；选书、定计划在词书页 / 计划页完成）。
- 查词中心暂无「加入词书」与例句展示；扩展词典词条（ECDICT 未收录）暂不能加入生词本或写笔记。
- 在线查词默认禁用（在线数据源未启用）。
- 跨 App `ACTION_PROCESS_TEXT` 独立查词页内的「词典管理」按钮暂无跳转。
- 精简学习模式、每日提醒、统计图表等 P1 项未实现。
- 仅提供 debug 签名构建（个人自用），未做 release 签名与混淆。

更多使用细节见 [`docs/USER_GUIDE.md`](docs/USER_GUIDE.md)。

## 数据来源与第三方

- **ECDICT**（MIT License，Copyright (c) 2025 Linwei）—— 内置词典库与词根 `wordroot` 数据；许可证见 `tools/data-pipeline/THIRD_PARTY_LICENSES/ECDICT-LICENSE.txt`。
- **FSRS**（MIT License）—— 间隔复习算法采用 FSRS-6，移植自 [py-fsrs](https://github.com/open-spaced-repetition/py-fsrs) 6.3.4。
- **Tatoeba 例句**（CC-BY 2.0 FR）—— 规划用于后续版本，当前版本未内置任何 Tatoeba 数据。
- 扩展词典由用户自行导入，本仓库 / APK 不内置任何第三方版权词典内容。
- `app/src/test/resources/feature/lookup/real/` 下为灵格斯 LDF 源格式测试样本（仅供单元测试，不进入 APK），来源与许可状态见该目录 `README.md`。

## 许可证

本项目源码采用 [MIT License](LICENSE)。
