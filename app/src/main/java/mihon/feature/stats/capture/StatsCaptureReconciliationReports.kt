package mihon.feature.stats.capture


/**
 * Drops process-local shadow-rollout evidence after all or part of the stats database is erased.
 */
internal fun clearStatsCaptureReconciliationReports() {
    MangaCaptureReconciliationReporter.clear()
    VideoCaptureReconciliationReporter.clear()
}
