# 公共 API 索引（A01 冻结）

> 版本：A01（2026-12-20）。后续会话**只读本索引与需要的接口文件**，不要整份重读。
> 源码根：`app/src/main/java/com/personal/offlinevocab/`；所有模型为纯 Kotlin（无 Android / Room 依赖），包 `core.model`。
> 规则：功能层不得直接拼 SQL、不得操作 Room Entity、不得绕过 `Scheduler` 改 FSRS 字段；UI 不直接引用 Room Entity。

## 1. 模型 `core.model`

| 文件 | 公开类型 |
|---|---|
| `WordModels.kt` | `WordSource(ECDICT/IMPORT, dbValue)`、`Word`（id, spelling, sw, phonetic, definition, translation, pos, collins, oxford, bnc, frq, tag, source；`translationLines()` / `firstTranslationLine()`）、`WordForm`、`WordRoot`、`RelatedWord`、`WordDetail(word, forms, lemmas, roots, relatedWords, studyState, inNotebook, notes, bookCodes)`、`WordListMode(BROWSE/LISTEN/FILTER/SPELL, routeValue)`、`WordListScope(All / Book(bookId) / Notebook / WrongWords, routeValue(), parse)`、`WordFilter(ALL/NEW/LEARNING/REVIEW/RELEARNING/MASTERED/IN_STUDY/NOTEBOOK/WRONG)`、`WordListQuery(bookId, filter, unitRange)`、`WordListItem` |
| `BookModels.kt` | `NOTEBOOK_BOOK_CODE="notebook"`、`BookSource(ECDICT/IMPORT/BBDC_EXPORT/NOTEBOOK, dbValue, isCustom)`、`BookType(BUILTIN/CUSTOM/NOTEBOOK)`、`Book(id, code, name, total, isCustom, source, createdAt；type/isNotebook)`、`UnitRange(start, endInclusive；count, contains)`、`BookPlan(book, cursor, startedAt, learnedCount, masteredCount, remainingNewCount, unitRange, unitRangeNewCount；progress/isStarted)`、`BookWordItem`、`CustomBookEntry(spelling, translation)`、`CustomBookImportRequest(name, entries, source, replaceExisting)`、`CustomBookImportPreview(…, recognizedRate)`、`CustomBookImportResult(book, importedCount, reusedEcdictCount, createdWordCount, duplicateCount, invalidCount, skippedExisting)` |
| `StudyModels.kt` | `Rating(AGAIN=1..EASY=4)`、`CardStatus(LEARNING/REVIEW/RELEARNING/MASTERED)`、`MasteredBy(MANUAL/GRADUATED)`、`SessionType(LEARN/REVIEW/REVIEW_VERIFY)`、`CardState`、`SchedulingResult(card, elapsedDays, scheduledDays)`、`StudyState(…, masteredAt, masteredBy；isMastered, toCardState(), fromCardState())`、`ReviewLog`、`DailyStat(day, newLearned, reviews, againCount, durationMs)`、`DueWord(word, state)`、`LearnOutcome(wordId, rating, errors, mastered)`、`LearnCommitResult(committedCount, newCursor, states)`、`ReviewApplyResult(state, log)`、`HomeOverview(activeBook, activeBookPlan, todayNewLearned, dailyNewTarget, newWordsToLearnNow, dueReviewCount, todayReviewsDone, masteredCount)` |
| `SessionModels.kt` | `Gate(INTRO/CHOICE_MEANING/LISTEN_CHOICE/SPELL/SPELL_HINT)`、`SessionConfig(groupSize=4, passStreak=3, requeueGapCorrect=2, requeueGapWrong=3, maxWrong=8, optionCount=4, ttsAvailable=true, seed=null)`、`SessionOption(id, text, wordId)`、`SessionTask(wordId, gate, sessionType, word, options, hint, autoSpeak, groupIndex)`、`SessionAnswer(SelfRating / Choice / Spelling)`、`SpellVerdict(Exact / Close(distance) / Wrong(distance))`、`TaskFeedback`、`SessionResult(…, toLearnOutcome())`、`SessionSummary`、`SessionWordSnapshot`、`SessionSnapshot(version=CURRENT_VERSION=1)` |
| `NotebookModels.kt` | `Note`、`NoteWithWord`、`NotebookEntry`、`WrongWordItem(word, wrongCount, lastWrongAt, studyState)` |
| `LookupModels.kt` | `DictSourceKind(LINGOES_TXT)`、`DictSourceMeta`、`DictSource(…, entryCount)`、`DictEntryDraft(headword, aliases, definition)`、`DictEntry(id, sourceId, headword, headwordLc, aliases, definition)`、`DuplicateDictPolicy(SKIP/OVERWRITE)`、`DictImportResult`、`DictHit(source, entry)`、`LookupHistoryItem`、`LookupFavorite`、`OnlineCacheEntry(queryLc, resultJson, fetchedAt)`、`OnlineMeaning`、`OnlineLookupResult` |
| `SettingsModels.kt` | `ThemeMode(SYSTEM/LIGHT/DARK, dbValue)`、`AppSettings(19 字段，见下)`＋`AppSettings.DEFAULTS` 与范围常量 |
| `BackupModels.kt` | `BACKUP_SCHEMA_VERSION=3`、`BackupCounts`、`BackupExportResult`、`BackupPrecheck`、`BackupImportMode(REPLACE/MERGE)`、`BackupImportReport` |
| `AppClock.kt` | `interface AppClock { now(); zoneId(); startOfLocalDay(); startOfNextLocalDay(); endOfLocalDay(); localDayString() }`（后四个有默认实现；`endOfLocalDay = startOfNextLocalDay - 1`） |
| `RandomSource.kt` | `interface RandomSource { nextInt(bound); nextInt(from, until); nextLong(); nextDouble(); fork(seed) }` |

### AppSettings 字段与 setting 键

`activeBookId(active_book_id=null)`、`dailyNew(20)`、`dailyReviewLimit(200)`、`autoPronounce(true)`、`speechRate(1.0f, 0.5–1.5)`、`showEnglishDefinition(false)`、`themeMode(system)`、`fontScale(1.0f, 0.85–1.3)`、`fontFamily("system")`、`passStreak(3, 3/4)`、`autoGraduateThresholdDays(0=关)`、`onboardingDone(false)`、`onlineLookupEnabled(true)`、`onlineLookupAuto(false)`、`listenIntervalSeconds(2, 2/4/6)`、`listenKeepScreenOn(true)`、`simpleMode(false)`、`reminderEnabled(false)`、`reminderMinutes(1200)`。
其余 setting 键：`active_book_id`、`daily_new`、`daily_review_limit`、`auto_pronounce`、`speech_rate`、`show_english_definition`、`theme_mode`、`font_scale`、`font_family`、`pass_streak`、`auto_graduate_threshold_days`、`onboarding_done`、`online_lookup_enabled`、`online_lookup_auto`、`listen_interval_seconds`、`listen_keep_screen_on`、`simple_mode`、`reminder_enabled`、`reminder_minutes`。

## 2. 仓库与服务接口

| 接口 | 文件 | 实现归属 | 主要方法（详见接口 KDoc） |
|---|---|---|---|
| `WordRepository` | `core/repository/WordRepository.kt` | A04 | `getWord`、`getWordsByIds`、`findWordBySpelling`、`findWordsByForm`、`getWordForms`、`getWordDetail`、`observeWordDetail`、`observeWordList`、`getWordList`、`countWordList`、`searchByPrefix`、`searchSimilar` |
| `BookRepository` | `core/repository/BookRepository.kt` | A04 | `observeBooks`、`observeActiveBook`、`observeBookPlan`、`getBook`、`getBookByCode`、`getActiveBookPlan`、`setActiveBook`、`getUnitRange`、`setUnitRange`、`resetBookProgress`、`previewCustomBook`、`importCustomBook`、`deleteCustomBook`、`observeBookWords`、`getBookWords`、`getNotebookBook` |
| `StudyRepository` | `core/repository/StudyRepository.kt` | A04 | `getStudyState`、`observeStudyState`、`getDueWords(limit)`、`observeDueCount()`、`getNextNewWords(bookId, limit)`、`countTodayLearnedNew()`、`commitLearnSession(bookId, outcomes, durationMs, cursorPosition)`、`applyReview(wordId, rating, durationMs)`、`logReviewVerify(wordId, correct, durationMs)`、`markMastered(wordId)`、`resumeLearning(wordId)`、`observeHomeOverview()`、`observeTodayStat()`、`getDailyStat(day)`、`saveSessionSnapshot`、`loadSessionSnapshot`、`clearSessionSnapshot` |
| `NotebookRepository` | `core/repository/NotebookRepository.kt` | A04 | `observeNotebook`、`observeNotebookCount`、`observeIsInNotebook`、`isInNotebook`、`addToNotebook`、`removeFromNotebook`、`toggleNotebook`、`observeNotes(wordId)`、`observeAllNotes()`、`addNote`、`updateNote`、`deleteNote`、`observeWrongWords` |
| `LookupRepository` | `core/repository/LookupRepository.kt` | A04 | `observeDictSources`、`getDictSource`、`findDictSourceByTitle`、`importDictSource(meta, entries, onDuplicateTitle)`、`setDictSourceEnabled`、`reorderDictSources`、`deleteDictSource`、`queryExtensionDicts(queryLc)`、`queryExtensionPrefix(prefixLc, limit)`、`observeHistory(limit)`、`recordLookup`、`deleteHistory`、`clearHistory`、`observeFavorites`、`addFavorite`、`removeFavorite`、`toggleFavorite`、`observeIsFavorite`、`getOnlineCache`、`putOnlineCache`、`clearOnlineCache` |
| `SettingsRepository` | `core/repository/SettingsRepository.kt` | A04 | `observeSettings()`、`getSettings()` ＋ 每个字段一个 `setXxx`（含 `setActiveBookId`）＋ `resetToDefaults()` |
| `BackupService` | `core/repository/BackupService.kt` | A14b | `export(includeLookupHistory=true): BackupExportResult`、`precheck(json): BackupPrecheck`、`import(json, mode=MERGE): BackupImportReport` |
| `Scheduler` | `core/scheduler/Scheduler.kt` | A05 | `first(wordId, rating, now): SchedulingResult`、`review(state, rating, now): SchedulingResult`（纯 Kotlin，无 DB） |
| `SpeechPlayer` | `core/audio/SpeechPlayer.kt` | A06 | `status: StateFlow<TtsStatus(INITIALIZING/READY/UNAVAILABLE)>`、`rate`、`setRate`、`speak(text, interrupt=true): Boolean`、`stop()`、`release()` |

### 关键行为口径（实现/消费必读）

- **今天本地 24:00**：`clock.startOfNextLocalDay(now)`；到期条件 `dueAt < startOfNextLocalDay(now)`，等价 `dueAt <= endOfLocalDay(now)`。
- **到期查询**：未掌握（`status != MASTERED`，含学习课结算后的 `LEARNING/RELEARNING` 与 `REVIEW`）且 `dueAt < startOfNextLocalDay(now)`，按 `dueAt` 升序；**MASTERED 永不进入到期查询**。`observeDueCount = min(到期总数, daily_review_limit)`。
- **commitLearnSession**：单事务；逐词 `Scheduler.first` → 写 `study_state` → 写 `review_log(LEARN)` → 更新 `daily_stat`（newLearned、againCount、durationMs）→ 推进 `book_progress.cursor`（`cursorPosition ?: 本批词最大 position`，只增不减；首次写 startedAt）。
- **applyReview**：单事务；`Scheduler.review` → 写 `study_state` → 写 `review_log(REVIEW)` → `daily_stat`（reviews+1、AGAIN 时 againCount+1、durationMs）。逐词立即提交。
- **logReviewVerify**：只写 `review_log(REVIEW_VERIFY, correct?GOOD:AGAIN, elapsed=0, scheduled=0)`；不改 `study_state`、不改 `daily_stat`。
- **markMastered / resumeLearning**：`MANUAL` 标熟任何时刻可调用（无记录则新建 MASTERED 行）；恢复学习仅对 MASTERED 生效 → `REVIEW`、`dueAt=now`、清空 mastered 字段，非 MASTERED 返回 null。
- **resetBookProgress**：仅删除“只属于该词书”的单词的 `study_state`（同时属于其它词书的共有词保留状态，蓝图 F6；保留 review_log），cursor=0、清 startedAt、清 unitRange。
- **自定义词书**：上限 5000 个有效唯一词；ECDICT 已收录复用原 `word.id`，未收录新建 `word.source=IMPORT`；大小写不敏感去重；同名书 `replaceExisting=false` 则 `skippedExisting=true` 不写库。
- **生词本虚拟词书**：`code="notebook"` 系统书始终存在；`NotebookRepository.add/remove/toggle` 同步 `book_word` 与 `book.total`。
- **错词**：最近 30 天内 `review_log.rating=AGAIN(1)`（LEARN/REVIEW/REVIEW_VERIFY 均计）的单词，按错误次数降序、最近错误时间降序（蓝图 F7，不单独建表）。
- **扩展词典**：只存用户导入内容；`queryExtensionDicts(queryLc)` 仅 enabled 词典、按 sortOrder，命中 `headword_lc` 或 `aliases`；每部词典最多一条，headword 精确优先。
- **备份 v3**：不含 `dict_entry` 正文与在线缓存；`precheck`/导入校验失败不得改动任何数据；`REPLACE` 单事务，`MERGE` 冲突以备份为准不删现有数据。
- **Scheduler**：v1 只做跨天排期，`dueAt = startOfLocalDay(now + ceil(intervalDays) 天)`，EASY>GOOD>HARD>AGAIN 的 dueAt 单调；A05 必须过 py-fsrs 200 条标准答案。

## 3. 路由 `ui.nav.Routes`

常量：`ONBOARDING="onboarding"`、`HOME="home"`、`LEARN="learn"`、`REVIEW="review"`、`BOOKS="books"`、`NOTEBOOK="notebook"`、`NOTES="notes"`、`SETTINGS="settings"`、`ABOUT="about"`、`BOOK_IMPORT="books/import"`、`LOOKUP_DICTS="lookup/dicts"`。
Pattern：`WORD_PATTERN="word/{wordId}"`、`BOOK_DETAIL_PATTERN="books/{bookId}"`、`BOOK_PLAN_PATTERN="books/{bookId}/plan"`、`WORD_LIST_PATTERN="wordlist/{mode}/{scope}"`、`LOOKUP_PATTERN="lookup?q={query}"`。
构造：`word(id)`、`bookDetail(id)`、`bookPlan(id)`、`wordList(mode, scope)`、`wordListForBook(mode, bookId)`、`lookup(query?=null)`；解析：`decodeQuery(raw)`、`parseWordListMode(raw)`、`parseWordListScope(raw)`。Args 常量：`ARG_WORD_ID`、`ARG_BOOK_ID`、`ARG_MODE`、`ARG_SCOPE`、`ARG_QUERY`。
底部导航：首页 / 词书 / 生词本 / 设置；学习与复习为全屏路由（隐藏底栏）。

## 4. 测试（全部在电脑 JVM 运行，不装手机）

命令：`./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain`（需 JDK 17+ 与 Android SDK；Windows 下用 `gradlew.bat`）。
- 纯 Kotlin 测试（JUnit4）：`CoreContractsTest`（9）、`ExampleUnitTest`（1）、A05 算法 34 项、A06 纯逻辑 38 项（`ui.theme.ThemeTest` 8、`ui.components.ComponentsLogicTest` 9、`core.audio.AndroidSpeechPlayerTest` 21）、A06 Liquid Glass 材质 4 项（`ui.theme.LiquidGlassTest`：圆角体系、浅/深材质差异、玻璃层合成后 WCAG AA 对比度、背景光斑几何）；A05 及后续算法测试直接放 `app/src/test/java/`。
- Android 运行时测试（Robolectric 4.18.1，`@RunWith(RobolectricTestRunner::class)`，`isIncludeAndroidResources = true`）：`core/database/AppDatabaseTest`（9）、`MigrationTest`（2）、`core/repository/RepositoryTest`（7）、`core/importer/DictImporterTest`（3，夹具在 `app/src/test/resources/`，真实 `dict/dict.db` 经 assets 读取）、A06 的 `AndroidSpeechPlayerRobolectricTest`（5）、Robolectric + Compose UI Test：`ThemeComposeTest`（3）、`ComponentsComposeTest`（11）、`GalleryRenderTest`（2）、`SpeechPlayerLifecycleComposeTest`（3）、`LiquidGlassComposeTest`（3：玻璃调色板随主题切换、面板点击/禁用语义、背景像素）；A06 Liquid Glass 后仍为 127 项既有 + 7 项新增 = **134 项**（`--rerun-tasks --no-build-cache` 真实执行全通过）。
- 测试注意事项：Room 用 `Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()`；`runBlocking` + `Flow.first()`；表格数据用 DAO 或 `openOrCreateDatabase` 构造。
- A06 新增测试依赖（仅测试/debug）：`androidx.compose.ui:ui-test-junit4`、`androidx.compose.ui:ui-test-manifest`（版本由既有 Compose BOM `2026.12.00` 管理）。Compose 测试模板：`@RunWith(RobolectricTestRunner::class)` + `@GraphicsMode(GraphicsMode.Mode.NATIVE)` + `@get:Rule val composeRule = createComposeRule()`；像素截图 `captureToImage()` 需先 `System.setProperty("robolectric.pixelCopyRenderMode", "hardware")`（见 `GalleryRenderTest`）。**不再使用 `connectedDebugAndroidTest` 反复装真机**；真机/模拟器只在最终界面验收时按主控指令使用（模拟器 adb 必须带 `-s emulator-5554`）。

## 5. 数据库（A03，A04 实现 Repository 时使用）

- `core/database/AppDatabase`：version **2**，`ALL_MIGRATIONS = [MIGRATION_1_2]`（A15/A04 接线时 `Room.databaseBuilder(...).addMigrations(*AppDatabase.ALL_MIGRATIONS)`；见 `DatabaseMigrations.CREATE_STATEMENTS_V2`）；导出 schema `app/schemas/com.personal.offlinevocab.core.database.AppDatabase/{1,2}.json`。
- DAO 获取器：`wordDao()`、`bookDao()`、`studyDao()`、`reviewLogDao()`、`dailyStatDao()`、`notebookDao()`、`noteDao()`、`settingDao()`、`metaDao()`、`dictDao()`、`lookupHistoryDao()`、`lookupFavoriteDao()`、`onlineCacheDao()`。
- Entity 包 `core.database`（均为 Room Entity，只有 Repository/Importer 可以引用）：`WordEntity/WordFormEntity/WordRootEntity/WordRootRelEntity/SentenceEntity/WordSentenceEntity/BookEntity/BookWordEntity/BookProgressEntity/BookUnitRangeEntity/StudyStateEntity/ReviewLogEntity/DailyStatEntity/NotebookItemEntity/NoteEntity/MetaEntity/SettingEntity/DictSourceEntity/DictEntryEntity/LookupHistoryEntity/LookupFavoriteEntity/OnlineLookupCacheEntity`。
- 投影：`DueWordRow(state, word)`、`WrongCountRow(wordId, wrongCount, lastWrongAt)`、`BookWordItemRow(word, position)`、`DictSourceWithCount(source, entryCount)`、`WordSpellingRow(id, spelling)`、`RootRelationRow(rootId, wordId)`。
- 关键约定：
  - `StudyDao.getDueWordRows(endOfToday, limit)` / `countDue(endOfToday)`：`status != 'MASTERED' AND due_at < :endOfToday`（LEARNING/REVIEW/RELEARNING 均参与复习）；`endOfToday = clock.startOfNextLocalDay(now)`。
  - `StudyDao.deleteExclusiveStatesInBook(bookId)`：重置本书进度只删“仅属于本书”的词状态（共有词保留）。
  - `ReviewLogDao.observeWrongCounts(cutoff)`：`rating=1 AND reviewed_at >= cutoff`（cutoff = now - 30 天），按次数降序/最近时间降序。
  - `DictEntryEntity.aliases` 以 `'\n'` 连接存储；`DictDao.findMatchingEntry(sourceId, queryLc, aliasToken="\n$queryLc\n")` headword 精确优先；`suggestPrefix(pattern, limit)` 的 pattern 需转义 `%/_` 并以 `%` 结尾；`updateSource` 不级联词条，`insertSource` 是 REPLACE（会级联删词条）。
  - `lookup_history` PK `(query, looked_at)`：记录前先 `deleteByQuery(query)` 再插入；`lookupFavoriteDao().insert` 冲突返回 `-1`。
  - 事务：`androidx.room.withTransaction { ... }`（Room 2.8.5 room-runtime 自带，无需额外依赖）。
  - 词典导入顺序 `word → word_form → book → book_word → word_root → word_root_rel`；回滚先 `bookDao().clearBookWords()` 再清 word 等。
  - `BookWordEntity` 对 `book/word` 是 NO ACTION 外键：删自定义书先删 `book_word`、`book_progress`、`book_unit_range` 再删 `book`。
  - DAO 均有 `getAll/insertAll/clear` 系列供备份使用；`book_progress`、`book_unit_range` 等也提供 `getAll/insertAll/clear`。
- 测试迁移说明：原 `src/androidTest` 的 11 项 Room/迁移测试已于 A04 期间迁移到 `src/test`（Robolectric），在电脑上 11/11 通过；`src/androidTest` 目前无测试文件。

## 6. A04 仓库实现入口（`core.repository.impl`）

- `SettingsRepositoryImpl(settingDao)`、`WordRepositoryImpl(wordDao, bookDao, studyDao, notebookDao, noteDao, reviewLogDao, clock)`、`BookRepositoryImpl(db, bookDao, studyDao, wordDao, notebookDao, settingsRepository, clock)`、`StudyRepositoryImpl(db, studyDao, reviewLogDao, dailyStatDao, bookDao, metaDao, settingsRepository, bookRepository, scheduler, clock)`、`NotebookRepositoryImpl(db, notebookDao, noteDao, wordDao, studyDao, bookDao, reviewLogDao, clock)`、`LookupRepositoryImpl(db, dictDao, lookupHistoryDao, lookupFavoriteDao, onlineCacheDao, clock)`、`SystemAppClock()`。
- `core.importer.DictImporter(context, db, clock, assetPath="dict/dict.db", batchSize=500, tempDir=context.cacheDir, assetOpener={ context.assets.open(it) })`：`isImported()`、`importIfNeeded(onProgress)` → `DictImportOutcome.AlreadyImported / Imported(...) / Failed(message, cause)`；进度 `DictImportProgress(table, importedRows, totalRows)`；不要在主线程调用。
- 迁移/导入注意：Room 构造需 `.addMigrations(*AppDatabase.ALL_MIGRATIONS)`；完整接线由 A15 负责。

## 7. A05 算法（`core.scheduler` / `core.practice`，纯 Kotlin）

- `core.scheduler.FsrsParams`：`FSRS_VERSION="6.3.4"`、`FSRS_ALGORITHM="FSRS-6"`、`PARAMETERS`（21 个 Double）、`DESIRED_RETENTION=0.9`、`MAXIMUM_INTERVAL_DAYS=36500`、`ENABLE_FUZZING=false`、`LEARNING_STEPS_ENABLED=false`、`RELEARNING_STEPS_ENABLED=false`、`STABILITY_MIN=0.001`、`MIN_DIFFICULTY=1.0`、`MAX_DIFFICULTY=10.0`、来源 URL/日期。
- `FsrsScheduler(zoneId = ZoneId.systemDefault(), parameters = FsrsParams.PARAMETERS) : Scheduler`：与 py-fsrs 6.3.4 `Scheduler(enable_fuzzing=False, learning_steps=(), relearning_steps=())` 等价；`first()` → LEARNING/RELEARNING(AGAIN)，`review()` → REVIEW/RELEARNING(AGAIN)；`dueAt = startOfLocalDay(now + intervalDays 天)`，`elapsedDays = (now-lastReviewAt)/86400000.0`。辅助：`retrievability(stability, elapsedDays)`、`startOfLocalDayPlusDays(nowMs, days)`。
- `Sm2Scheduler(zoneId = ZoneId.systemDefault()) : Scheduler`：降级实现；`stability` 存间隔（天）、`difficulty` 存 EF；`quality(rating)`、`updateEaseFactor(ef, q)`。
- `core.practice.SpellJudge`：`normalize(s)`、`tolerance(expectedRaw)`、`judge(expectedRaw, inputRaw): SpellVerdict`（Exact/Close/Wrong，Close 也算对）。
- `core.practice.Levenshtein`：`distance(a,b)`、`distanceBounded(a,b,maxDistance)`（超限返回 maxDistance+1）。
- `core.practice.OptionPicker`：`seedFor(wordId, stepIndex) = wordId*31+stepIndex`、`primaryPos(word)`、`pickMeaningOptions(correct, candidates, optionCount=4, rng)`、`pickSpellingOptions(correct, candidates, optionCount=4, rng)`；`SessionOption(id=wordId 字符串, text, wordId)`；候选不足时返回实际可用项。
- `core.practice.SeededRandomSource(seed): RandomSource`（`fork(seed)` 派生独立源）。
- `core.practice.DailyPlanner.plan(clock, now, settings, todayStat, nextNewWordIds, dueWordIds, allowExtraNew=false): DailyPlan`（day、newWordIds、reviewWordIds、dailyNewTarget、todayNewLearned、remainingNewQuota、dailyReviewLimit、dueCount、newTargetReached、extraNewApplied）。
- `core.practice.Proficiency`：`dotLevel(status, stability)`、`dotLevel(state?)`（MASTERED→7；stability 阈值 1/3/7/14/30/60/120 → 0..7）。
- 标准答案：`app/src/test/resources/fsrs_golden.json`（py-fsrs 6.3.4，200 例：100 新词 + 100 已学词）；生成脚本 `tools/data-pipeline/make_fsrs_golden.py`。测试 `FsrsSchedulerTest` 4 项（含 200 例逐项 ≤1e-6 比对与版本强校验）、`Sm2SchedulerTest` 5、`SpellJudgeTest` 8、`OptionPickerTest` 8、`DailyPlannerTest` 6、`ProficiencyTest` 3。

## 8. A06 共享 UI 与音频（`ui.theme` / `ui.components` / `core.audio`）

> 所有组件只依赖参数 + 回调（及 `core.model` 纯数据模型 / `core.practice.Proficiency`），不访问 Repository/Room。页面根主题由 A15 统一接线，页面内直接用 `MaterialTheme`。
> **2026-12-20 Liquid Glass 改版（A06-liquid-glass）**：共享 UI 全面改为 iOS 26 风格液态玻璃 —— 半透明磨砂玻璃面板、顶部受光高光 + 底部内阴影 + 斜向光泽 + 冷暖折射边缘 + 渐变描边 + 多层柔和投影、大圆角/胶囊控件与氛围光斑背景。对外组件签名保持兼容（见下方说明）；新增 `LiquidGlassSurface` / `LiquidGlassBackground` 与 `LocalLiquidGlass` 材质令牌。

### 8.1 `ui.theme`

| 符号 | 说明 |
|---|---|
| `OfflineVocabTheme(themeMode = ThemeMode.SYSTEM, fontScale = 1.0f, fontFamily = "system", systemInDarkTheme = isSystemInDarkTheme(), content)` | 应用主题：浅色/深色/跟随系统；`fontScale` 夹取 0.85–1.3 后与系统 fontScale 相乘并覆盖 `LocalDensity.fontScale`（仅缩放 sp）；`fontFamily` 映射 `AppFontFamily`，未知回退 system；提供 `LocalRatingColors` 与 `LocalLiquidGlass`（玻璃材质随浅/深切换）。配色刷新为 Liquid Glass 蓝青清透体系，深色主色 `#9CC7FF`、浅色主色 `#0A58CC`。 |
| `ObserveAppTheme(settings: Flow<AppSettings>, content)` | 订阅设置流，主题/字号/字体变化即时重组（不重启）。 |
| `SettingsTheme(repository: SettingsRepository, content)` | 直接绑定设置仓库的根主题宿主（A15 在 NavHost 外层包裹；首帧 `AppSettings.DEFAULTS`）。 |
| `resolveDarkTheme(mode: ThemeMode, systemInDarkTheme: Boolean): Boolean` | 纯函数：SYSTEM 跟随系统；LIGHT 恒浅；DARK 恒深。 |
| `normalizeFontScale(scale: Float): Float` | 夹取 0.85–1.3，NaN → 1.0。 |
| `FontScalePreset(label, scale)` | 四档字号：`SMALL(小, 0.85)`、`STANDARD(标准, 1.0)`、`LARGE(大, 1.15)`、`EXTRA_LARGE(特大, 1.3)`；`nearest(scale)` 取最近档位。A14b 设置页用。 |
| `AppFontFamily(id, label, family)` | 字体选项：`SYSTEM("system","系统默认")`、`SERIF("serif","衬线体")`、`SANS_SERIF("sans_serif","无衬线体")`、`MONOSPACE("monospace","等宽体")`、`CURSIVE("cursive","手写体")`；`fromId(id)` 大小写/空白容错，未知/null 回退 SYSTEM（`DEFAULT`）；全部系统内置字体族。 |
| `buildAppTypography(fontFamily = FontFamily.Default): Typography` | 15 个 M3 文本样式统一字体族；Liquid Glass 改版收紧标题字距、放大展示层级（headlineLarge 36sp/44sp 等）、统一半粗层级，不打包字体文件。 |
| `RatingColors` / `LocalRatingColors` | 评分语义配色（again/hard/good/easy 的 Container/Content/Accent），由主题按浅/深提供；`RatingBar` 内部使用（Container 作玻璃染色层、Accent 作折射边缘、Content 为文字色，均已验证 AA 对比度）。 |
| `LiquidGlassTokens` | 材质令牌：`CardCorner=32dp`、`PanelCorner=30dp`、`FieldCorner=26dp`、`ControlCorner=22dp`、`CAPSULE_PERCENT=50`、`BorderWidth=1dp`、`SpecularWidth=1.5dp`、`RefractionWidth=1.75dp`、`PRESSED_SCALE=0.975f`、`DISABLED_ALPHA=0.55f`。 |
| `GlassStyle(fillTop/Mid/Bottom, tintTop/Mid/Bottom, borderTop/Mid/Bottom, rimHighlight, innerShadow, sheen, refractionCool/Warm, shadow, shadowElevation)` | 一套玻璃材质绘制规格（半透明渐变底 + 可选染色 + 渐变描边 + 顶部高光 + 底部内阴影 + 斜向光泽 + 冷暖折射边缘 + 柔和投影）。 |
| `GlassBlob(xFraction, yFraction, radiusFraction, color)` | 背景氛围光斑（相对坐标的柔和径向渐变）。 |
| `LiquidGlassPalette` / `LocalLiquidGlass` | 浅/深两套玻璃调色板：`regular`（卡片）、`thin`（薄玻璃/输入/圆形按钮）、`focused`（输入聚焦）、`prominent`（主色 CTA）、`backgroundBlobs`、玻璃珠高光/边缘/按压覆盖色；`tinted(tint, rim, elevation)` 以语义色派生染色胶囊玻璃。未包裹主题时回退浅色。 |

### 8.2 `ui.components`

| 组件/符号 | 签名要点与行为 |
|---|---|
| `LiquidGlassSurface(modifier, shape, style, onClick, enabled, role, contentPadding, contentAlignment, content)` | **新增**：可复用液态玻璃面板（纯 Compose 绘制，无新依赖、minSdk 24 全版本可用）：半透明磨砂渐变 + 顶部受光 + 底部内阴影 + 斜向光泽 + 冷暖折射边缘 + 渐变描边 + 多层柔和投影；`onClick` 非空时带按压缩放（0.975）与禁用透明度/语义。Compose 1.13.1 无 backdrop blur 公共 API，通透感由半透明层叠加氛围背景实现。 |
| `LiquidGlassBackground(modifier, content)` | **新增**：页面氛围背景（主题底色 + 柔和径向彩色光斑）；A15 可在 NavHost 外层以 `LiquidGlassBackground(Modifier.fillMaxSize()) { ... }` 包裹。 |
| `VocabTestTags` | 语义测试标签：`WORD_CARD`、`RATING_AGAIN/HARD/GOOD/EASY/REVEAL`、`SPELLING_FIELD/SUBMIT/FEEDBACK`、`PROGRESS_DOTS`、`SPEAKER_BUTTON`、`MEANING_LIST`、`EMPTY_STATE`（未变）。 |
| `SpeakerButton(onClick, modifier = Modifier, enabled = true, contentDescription = "朗读", size = 48.dp)` | 喇叭按钮（48dp 圆形薄玻璃 + 主色/静音图标）；`enabled=false` 用静音图标、禁用语义与半透明；纯回调。 |
| `ProgressDots(level, modifier, activeColor, inactiveColor, dotSize = 8.dp, spacing = 4.dp)` | 8 颗液态玻璃珠槽位，点亮前 `normalizeDotLevel(level)` 颗（L0=0 … L7=7）；语义 `contentDescription = "熟练度 L{level}"` + `testTag=PROGRESS_DOTS`（未变）。 |
| `ProgressDots(state: StudyState?, …)` / `ProgressDots(status: CardStatus, stability: Double, …)` | 复用 `Proficiency.dotLevel`（MASTERED→L7；无记录→L0）。 |
| `ProgressDotsDefaults`、`normalizeDotLevel(level)`、`filledDotCount(level)` | `DOT_COUNT=8`；夹取/点亮数纯函数。 |
| `WordCard(spelling, modifier, phonetic, translation, englishDefinition, showTranslation = true, showEnglishDefinition = false, dotLevel: Int? = null, onSpeak: (() -> Unit)? = null, speakEnabled = true, onClick: (() -> Unit)? = null, contentPadding)` | 单词卡片（32dp 大圆角磨砂玻璃面板 + 渐变发丝分割线）；拼写 + 音标（`formatPhonetic`）+ 可选喇叭（仅 `onSpeak != null`）+ 可选圆点 + 可选释义/英文释义；`showTranslation` 控制释义显隐；**默认 `contentPadding` 改为 `PaddingValues(horizontal = 22.dp, vertical = 26.dp)`**（仍可覆盖）。`WordCard(word: Word, …)` 重载。 |
| `formatPhonetic(raw: String?): String?` | 去空白、空→null、无定界符时补 `/…/`（已有 `/…/` 或 `[…]` 保留）。 |
| `RatingBar(onRating: (Rating) -> Unit, modifier, showEasy = true, enabled = true, revealLabel: String? = null, onReveal: (() -> Unit)? = null)` | 三档大按钮 忘记了→AGAIN / 模糊→HARD / 认识→GOOD（左到右，64dp 高胶囊染色磨砂玻璃）；小按钮 很简单→EASY（48dp 胶囊）；`revealLabel`+`onReveal` 显示「看答案」轻质玻璃胶囊（G0 自评）。 |
| `PRIMARY_RATING_BUTTONS`、`RatingButtonSpec`、`EASY_RATING_LABEL` | 固定映射/文案/标签常量。 |
| `SpellingField(value, onValueChange, onSubmit, modifier, enabled = true, hint: String? = null, verdict: SpellVerdict? = null, expected: String? = null, submitLabel = "确认", showSubmitButton = true)` | 受控拼写输入（26dp 圆角玻璃输入框：聚焦蓝色折射描边、正确染绿、错误染红；54dp 胶囊主色玻璃「确认」）；关闭自动纠错/首字母大写；IME Done 与「确认」触发 `onSubmit`（空文本禁用）；按 `verdict` 显示反馈；Close/Wrong 且给 `expected` 时显示「你的拼写/正确拼写」并高亮错位字符。内部改用 `BasicTextField`（保留受控 value/onValueChange 与既有测试语义）。 |
| `SpellingFeedback.isCorrect/isError/message(verdict)` | Exact 与 Close 均算对；文案：「拼写正确」/「拼写正确（与正确拼写相差 N 个字母）」/「拼写错误」。 |
| `SpellingDiff.diff(expected, input): Result(expectedMismatch, inputMismatch)` | 大小写不敏感 Levenshtein 对齐，返回两侧错位字符下标。 |
| `MeaningList(lines, modifier, textStyle, lineSpacing)` / `MeaningList(word: Word, …)` | 释义行列表（主色加粗圆点前缀；不额外包裹玻璃面板，避免与宿主卡片嵌套）。 |
| `EmptyState(title, modifier, message = null, actionLabel = null, onAction = null)` | 空状态占位（30dp 圆角磨砂玻璃面板 + 48dp 胶囊主色玻璃操作按钮）。 |

### 8.3 `core.audio`

| 符号 | 说明 |
|---|---|
| `SpeechPlayer` / `TtsStatus` | A01 契约未变（`INITIALIZING/READY/UNAVAILABLE`）。 |
| `AndroidSpeechPlayer(context)` | 系统 TTS 实现（**主线程构造**）。初始化成功 → `setLanguage(Locale.US)` + 仅选离线英文语音（`language=="en" && !requiresNetwork`，优先 US → 高音质 → name）→ `setVoice` → 套用语速 → `READY`；初始化失败/无离线英文语音（含只有需联网语音，蓝图 `ONLINE_ONLY` 并入 `UNAVAILABLE`）/异常 → `UNAVAILABLE`。`speak` 未就绪/空文本/被节流/失败一律返回 `false` 不抛异常；`interrupt=true`（`QUEUE_FLUSH`）有 300ms 连点节流（`DEFAULT_THROTTLE_MS`），`interrupt=false`（`QUEUE_ADD`）不节流；`stop()` 清节流窗口；`setRate` 夹取 0.5–1.5；`release()` 幂等、先 stop 后 shutdown、之后 speak 恒 false、status=UNAVAILABLE。**判断可用性看 `status`，不要用 `speak()` 返回值。** |
| `SpeechPlayerEffect(player: SpeechPlayer, releaseOnDispose: Boolean = true)` | Composable 生命周期托管：`ON_STOP` → `stop()`；离开组合 → `stop()` + 按需 `release()`。页面独占实例用默认 true；共享单例必须传 `releaseOnDispose = false`（只 stop），否则其它页面拿到已释放实例。 |
