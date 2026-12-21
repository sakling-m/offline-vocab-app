package com.personal.offlinevocab.core.repository.impl

import com.personal.offlinevocab.core.model.AppClock
import java.time.ZoneId

/** 生产环境时钟：系统当前时间 + 系统默认时区。测试请注入固定 Fake。 */
class SystemAppClock : AppClock {
    override fun now(): Long = System.currentTimeMillis()

    override fun zoneId(): ZoneId = ZoneId.systemDefault()
}
