package app.khutru

/** Debug builds: logs how long a block took under the "KhutruPerf" tag (to check speed with lots of data). */
inline fun <T> perf(what: String, block: () -> T): T {
    if (!BuildConfig.TEST_TOOLS) return block()
    val t0 = System.nanoTime()
    return block().also { android.util.Log.d("KhutruPerf", "$what: ${(System.nanoTime() - t0) / 1_000_000} ms") }
}

/** Test builds: logs a start-up step with the time since the process started (to see where start-up time goes). */
fun startupMark(what: String) {
    if (!BuildConfig.TEST_TOOLS) return
    val ms = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
    android.util.Log.d("KhutruPerf", "startup $what at $ms ms")
}

/** Debug builds: logs when this flow first emits, counted from [since] (System.nanoTime), to find what holds a screen up. */
fun <T> kotlinx.coroutines.flow.Flow<T>.logFirst(what: String, since: Long): kotlinx.coroutines.flow.Flow<T> {
    if (!BuildConfig.TEST_TOOLS) return this
    var logged = false
    return kotlinx.coroutines.flow.flow {
        collect { v ->
            if (!logged) { logged = true; android.util.Log.d("KhutruPerf", "$what first after ${(System.nanoTime() - since) / 1_000_000} ms") }
            emit(v)
        }
    }
}
