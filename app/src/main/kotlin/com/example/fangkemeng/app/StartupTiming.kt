package com.example.fangkemeng.app

import android.os.SystemClock
import android.os.Trace
import android.util.Log

/** 启动计时从 Application 开始；各资源阶段同时写入系统追踪，便于区分解析与原生提交。 */
internal object StartupClock {
    private var started = 0L
    fun begin() { started = SystemClock.elapsedRealtime() }
    fun elapsed() = SystemClock.elapsedRealtime() - started
}

internal class StartupTiming(private val stage: String) {
    private val costs = linkedMapOf<String, Long>()

    fun <T> measure(name: String, action: () -> T): T {
        val began = SystemClock.elapsedRealtimeNanos()
        Trace.beginSection("FangStartup/$stage/$name")
        return try { action() } finally {
            Trace.endSection()
            val duration = SystemClock.elapsedRealtimeNanos() - began
            synchronized(costs) { costs[name] = (costs[name] ?: 0L) + duration }
        }
    }

    fun report() {
        val values = synchronized(costs) { costs.map { (name, ns) -> "$name=${ns / 1_000_000}ms" } }
        // 发布构建也保留每阶段一次的摘要，详细依赖库日志仍由现有压缩规则移除。
        Log.println(Log.INFO, "FangkemengStartup", "$stage ${values.joinToString(" ")} launchMs=${StartupClock.elapsed()}")
    }
}
