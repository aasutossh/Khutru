package app.khutru

/** Debug builds: logs how long a block took under the "KhutruPerf" tag (to check speed with lots of data). */
inline fun <T> perf(what: String, block: () -> T): T {
    if (!BuildConfig.DEBUG) return block()
    val t0 = System.nanoTime()
    return block().also { android.util.Log.d("KhutruPerf", "$what: ${(System.nanoTime() - t0) / 1_000_000} ms") }
}
