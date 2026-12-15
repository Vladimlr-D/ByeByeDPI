package io.github.romanvht.byedpi.benchmark

/** Local short clip only. No continuity PASS or application qualification. */
internal class LocalVideoTrace {
    var firstMs: Long? = null
        private set
    var progressMs = 0L
        private set
    private var lastMs = 0L
    private var lastPts = 0L
    private var buffering = false
    private var pendingBuffer = false
    private var interrupted = false
    var status = "UNKNOWN"
        private set

    fun frame(ms: Long, pts: Long, width: Int, height: Int) {
        if (status == "ERROR") return
        if (width <= 0 || height <= 0 || pts < 0 || ms < lastMs) return error()
        if (firstMs == null) {
            firstMs = ms
            status = "SHORT"
        } else if (!interrupted) {
            if (pts <= lastPts) return error()
            progressMs += pts - lastPts
            if (ms - lastMs >= 1000 && status != "REBUFFER")
                status = if (pendingBuffer) "REBUFFER" else "FRAME_GAP"
        }
        lastPts = pts
        lastMs = ms
        interrupted = false
        pendingBuffer = buffering
    }

    fun interrupt(reason: String) {
        require(reason == "PAUSE" || reason == "SEEK")
        interrupted = true
        pendingBuffer = false
        if (status == "SHORT") status = reason
    }

    fun buffer(active: Boolean) {
        buffering = active
        if (active && firstMs != null && !interrupted) pendingBuffer = true
    }

    fun error() { status = "ERROR" }
}
