package com.movitour.driver.data

import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

/** Use Ecuador service time and the original registration time, not a moving 60-minute threshold. */
internal object DispatchSchedule {
    private val zone = ZoneId.of("America/Guayaquil")
    private val omittedTime = LocalTime.of(12, 0, 59, 917_000_000)

    fun releaseAt(service: String, created: String?): Instant? = runCatching {
        val scheduled = OffsetDateTime.parse(service).toInstant()
        val registered = created?.let { OffsetDateTime.parse(it).toInstant() } ?: return null
        val local = scheduled.atZone(zone)
        val anotherDay = local.toLocalDate().isAfter(registered.atZone(zone).toLocalDate())
        val hasHour = local.toLocalTime() != omittedTime
        if (!anotherDay && (!hasHour || scheduled.isBefore(registered.plusSeconds(3000)))) return null
        // A date without an hour must not use the database's display placeholder as a pickup time.
        if (!hasHour) return local.toLocalDate().atStartOfDay(zone).toInstant()
        maxOf(registered, scheduled.minusSeconds(1200))
    }.getOrNull()

    fun reminderDue(release: Instant?, service: String, now: Instant): Boolean =
        release != null && !now.isBefore(release) && runCatching {
            val target = OffsetDateTime.parse(service).atZoneSameInstant(zone)
            if (target.toLocalTime() == omittedTime) now.atZone(zone).toLocalDate() == target.toLocalDate()
            else now.isBefore(target.toInstant())
        }.getOrDefault(false)
}
