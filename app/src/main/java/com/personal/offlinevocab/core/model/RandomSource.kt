package com.personal.offlinevocab.core.model

/**
 * 可注入随机源（A05 OptionPicker / A08 SessionEngine 等算法不得直接使用全局 Random）。
 * 实现可包装 kotlin.random.Random；fork(seed) 返回独立的确定性随机源，用于固定种子测试。
 */
interface RandomSource {
    /** [0, bound) 的整数；bound > 0。 */
    fun nextInt(bound: Int): Int

    /** [from, until) 的整数。 */
    fun nextInt(from: Int, until: Int): Int

    fun nextLong(): Long

    /** [0.0, 1.0) 的浮点数。 */
    fun nextDouble(): Double

    /** 派生一个以 seed 初始化的独立随机源。 */
    fun fork(seed: Long): RandomSource
}
