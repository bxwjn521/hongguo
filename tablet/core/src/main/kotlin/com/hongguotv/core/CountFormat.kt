// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

/**
 * 统一的数量显示格式：
 * - 1000 以内直接显示整数；
 * - 1000～9999 显示为保留 1 位小数的 k（如 1.5k）；
 * - 10000 以上显示为保留 2 位小数的 万（如 1.23万）。
 */
fun formatCount(count: Long): String {
    val value = count.coerceAtLeast(0L)
    if (value < 1000L) return value.toString()
    if (value < 10000L) {
        val tenths = value / 100L
        return "${tenths / 10L}.${tenths % 10L}k"
    }
    val hundredths = value / 100L
    return "${hundredths / 100L}.${(hundredths % 100L).toString().padStart(2, '0')}万"
}
