package com.personal.offlinevocab.core.scheduler

/**
 * FSRS 参数与版本钉死（A05）。
 *
 * - 算法版本：FSRS-6（21 个参数，w20 为衰减系数 decay）
 * - 移植自官方 py-fsrs **6.3.4** 默认 Scheduler（DEFAULT_PARAMETERS / FSRS_DEFAULT_DECAY）
 * - 来源：https://github.com/open-spaced-repetition/py-fsrs （PyPI 包 `fsrs`，获取日期 2026-12-20）
 * - 与 `tools/data-pipeline/make_fsrs_golden.py` 生成的 `app/src/test/resources/fsrs_golden.json`
 *   文件头 `py_fsrs_version` 必须一致，否则 `FsrsSchedulerTest` 必须失败。
 *
 * 应用适配（v2.2 §5.4）：同一天内的回流不经过 FSRS，只做跨天排期，所以调度器关闭
 * learning_steps / relearning_steps 与随机 fuzz（enable_fuzzing=false），保证答案确定；
 * 其余公式、默认参数、目标保持率 0.9、最大间隔 36500 天与官方默认完全一致。
 */
object FsrsParams {
    /** py-fsrs 版本（与 fsrs_golden.json 的 py_fsrs_version 比对）。 */
    const val FSRS_VERSION = "6.3.4"
    const val FSRS_ALGORITHM = "FSRS-6"
    const val PARAMS_SOURCE_URL = "https://github.com/open-spaced-repetition/py-fsrs"
    const val PARAMS_FETCHED_DATE = "2026-12-20"

    const val DESIRED_RETENTION = 0.9
    const val MAXIMUM_INTERVAL_DAYS = 36500
    const val ENABLE_FUZZING = false
    const val LEARNING_STEPS_ENABLED = false
    const val RELEARNING_STEPS_ENABLED = false

    const val STABILITY_MIN = 0.001
    const val MIN_DIFFICULTY = 1.0
    const val MAX_DIFFICULTY = 10.0

    /** py-fsrs 6.3.4 `DEFAULT_PARAMETERS`（21 个）。 */
    val PARAMETERS: List<Double> = listOf(
        0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194,
        0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629,
        1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
    )
}
