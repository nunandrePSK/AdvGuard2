package com.advguard.app.sync

import com.advguard.app.data.TrackStore
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking

/**
 * Base comum: recebe percursos vindos do outro aparelho e guarda-os na lista.
 * O Android acorda este serviço sozinho quando chega um envio, mesmo com a app fechada.
 */
abstract class TrackReceiverService : WearableListenerService() {

    /** Caminho que este aparelho aceita (PATH_ROUTE no relógio, PATH_TRACK no telemóvel). */
    abstract val acceptPath: String

    /** Prefixo do id do percurso guardado, para se saber de onde veio. */
    abstract val idPrefix: String

    /** Chamado depois de guardar (por exemplo para vibrar ou mostrar um aviso). */
    open fun onReceived(name: String, id: String) {}

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        // Os eventos só são válidos dentro desta função, por isso copiamos ("freeze") antes de mais nada.
        val items = dataEvents
            .filter { it.type == DataEvent.TYPE_CHANGED }
            .map { it.dataItem.freeze() }
            .filter { it.uri.path?.startsWith(acceptPath) == true }
        if (items.isEmpty()) return
        runBlocking {
            val me = runCatching { WearSync.localNodeId(this@TrackReceiverService) }.getOrNull()
            val store = TrackStore(this@TrackReceiverService)
            val seen = getSharedPreferences("wear_received", MODE_PRIVATE)
            for (item in items) {
                if (item.uri.host == me) continue
                val received = runCatching { WearSync.read(this@TrackReceiverService, item) }.getOrNull()
                if (received != null && received.points.size >= 2) {
                    // A mesma volta (mesma hora de início e mesmo nº de pontos) só entra uma vez.
                    val pts = received.points
                    val key = "${pts.first().time}_${pts.last().time}_${pts.size}"
                    if (!seen.contains(key)) {
                        val prefix = if (received.imported) TrackStore.PREFIX_IMPORTED else idPrefix
                        val id = store.import(received.name, pts, prefix)
                        seen.edit().putBoolean(key, true).apply()
                        onReceived(received.name, id)
                    }
                }
                WearSync.delete(this@TrackReceiverService, item.uri)
            }
        }
    }
}
