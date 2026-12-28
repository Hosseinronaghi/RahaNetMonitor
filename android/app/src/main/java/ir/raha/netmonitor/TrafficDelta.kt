package ir.raha.netmonitor

/** Pure byte-counter arithmetic, independently testable without an Android device. */
object TrafficDelta {
    fun calculate(
        currentRx: Long, currentTx: Long, previousRx: Long, previousTx: Long
    ): Pair<Long, Long>? {
        // A negative counter change is a reset or a change in OS accounting buckets,
        // not valid traffic. Never turn it into a positive alert.
        if (currentRx < 0 || currentTx < 0 || previousRx < 0 || previousTx < 0) return null
        if (currentRx < previousRx || currentTx < previousTx) return null
        return (currentRx - previousRx) to (currentTx - previousTx)
    }
}
