package com.movitour.driver.data

import java.time.Instant

fun main() {
    val registration = "2026-12-15T13:00:00-05:00"
    check(DispatchSchedule.releaseAt("2026-12-15T13:00:00-05:00", registration) == null)
    check(DispatchSchedule.releaseAt("2026-12-15T13:49:59-05:00", registration) == null)
    val release = DispatchSchedule.releaseAt("2026-12-15T13:50:00-05:00", registration)
    check(release == Instant.parse("2026-12-15T18:30:00Z"))
    check(!DispatchSchedule.reminderDue(release, "2026-12-15T13:50:00-05:00", Instant.parse("2026-12-15T18:29:59Z")))
    check(DispatchSchedule.reminderDue(release, "2026-12-15T13:50:00-05:00", Instant.parse("2026-12-15T18:30:00Z")))
    check(!DispatchSchedule.reminderDue(release, "2026-12-15T13:50:00-05:00", Instant.parse("2026-12-15T18:50:00Z")))
    check(DispatchSchedule.releaseAt("2026-12-16T00:05:00-05:00", "2026-12-15T22:00:00-05:00") == Instant.parse("2026-12-16T04:45:00Z"))
    check(DispatchSchedule.releaseAt("2026-12-16T00:05:00-05:00", "2026-12-15T23:55:00-05:00") == Instant.parse("2026-12-16T04:55:00Z"))
    check(DispatchSchedule.releaseAt("2026-12-16T12:00:59.917-05:00", registration) == Instant.parse("2026-12-16T05:00:00Z"))
    check(DispatchSchedule.releaseAt("2026-12-15T12:00:59.917-05:00", "2026-12-15T09:00:00-05:00") == null)
    check(DispatchSchedule.releaseAt("inválida", registration) == null)
    println("PASS: umbral, aviso -20, medianoche Ecuador y horario no especificado")
}
