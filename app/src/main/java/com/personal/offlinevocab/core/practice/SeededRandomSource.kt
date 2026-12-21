package com.personal.offlinevocab.core.practice

import com.personal.offlinevocab.core.model.RandomSource
import kotlin.random.Random

/** 生产/测试通用随机源：包装 kotlin.random.Random，可按 seed 完全复现。 */
class SeededRandomSource(seed: Long) : RandomSource {
    private val random = Random(seed)

    override fun nextInt(bound: Int): Int = random.nextInt(bound)

    override fun nextInt(from: Int, until: Int): Int = random.nextInt(from, until)

    override fun nextLong(): Long = random.nextLong()

    override fun nextDouble(): Double = random.nextDouble()

    override fun fork(seed: Long): RandomSource = SeededRandomSource(seed)
}
