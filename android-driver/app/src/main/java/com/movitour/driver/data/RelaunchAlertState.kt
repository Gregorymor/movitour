package com.movitour.driver.data

import android.content.SharedPreferences
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

/** Only server-authorized, currently eligible events; never derives access from a voucher. */
@Serializable
data class RelaunchEvent(val id: String, val evento: String, @SerialName("enviado_en") val sentAt: String) {
    fun valid() = runCatching { UUID.fromString(id); UUID.fromString(evento); Instant.parse(sentAt); true }.getOrDefault(false)
    fun time() = Instant.parse(sentAt)
}
internal fun latestRelaunchEvents(rows: List<RelaunchEvent>) = rows.filter { it.valid() }.groupBy { it.id }
    .mapValues { (_, items) -> items.maxWith(compareBy<RelaunchEvent> { it.time() }.thenBy { it.evento }) }

/** Main-thread, session-scoped. Consumed event survives process death, independently of ride UUID.
 * An older or repeated poll cannot reset an already-presented ride or its deadline.
 */
class RelaunchAlertState(private val prefs: SharedPreferences, private val driver: String) {
    private val current = mutableMapOf<String,RelaunchEvent>()
    private fun key(id:String) = "seen:$driver:$id"
    fun event(id:String):String? = current[id]?.evento
    fun reconcile(events: Collection<RelaunchEvent>, shown: MutableSet<String>, deadlines: MutableMap<String,Long>?, cancel: (String)->Unit): Set<String> {
        val changed = mutableSetOf<String>()
        for ((id, next) in latestRelaunchEvents(events.toList())) {
            val old=current[id]
            if(old!=null && (next.time()<old.time() || next.evento==old.evento || next.time()==old.time() && next.evento<=old.evento)) continue
            current[id]=next
            deadlines?.remove(id)
            cancel(id)
            if(prefs.getString(key(id),null)==next.evento) shown.add(id) else { shown.remove(id); changed.add(id) }
        }
        return changed
    }
    fun alreadyPresented(id:String) = current[id]?.let { prefs.getString(key(id),null)==it.evento } == true
    fun markPresented(id:String) {
        current[id]?.let { prefs.edit().putString(key(id),it.evento).apply() }
    }
}
