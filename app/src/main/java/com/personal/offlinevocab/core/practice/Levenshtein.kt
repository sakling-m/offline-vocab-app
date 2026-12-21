package com.personal.offlinevocab.core.practice

import kotlin.math.abs

/** 编辑距离（经典动态规划，两行滚动数组）。 */
object Levenshtein {
    /**
     * 完整 Levenshtein 距离（插入/删除/替换代价均为 1）。
     * 空串与长度 n 的串距离为 n。
     */
    fun distance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = cur
            cur = tmp
        }
        return prev[b.length]
    }

    /**
     * 带上限的 Levenshtein 距离：行最小值超过 [maxDistance] 时提前返回 maxDistance + 1。
     * 结果 <= maxDistance 时与 [distance] 精确一致；返回 maxDistance + 1 表示“超过上限”。
     */
    fun distanceBounded(a: String, b: String, maxDistance: Int): Int {
        if (a == b) return 0
        if (maxDistance < 0) return 1
        if (maxDistance == 0) return 1 // a != b，距离必 >= 1
        if (abs(a.length - b.length) > maxDistance) return maxDistance + 1
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            val ca = a[i - 1]
            for (j in 1..b.length) {
                val cost = if (ca == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowMin) rowMin = cur[j]
            }
            if (rowMin > maxDistance) return maxDistance + 1
            val tmp = prev
            prev = cur
            cur = tmp
        }
        return prev[b.length]
    }
}
