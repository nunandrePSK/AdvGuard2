package com.advguard.wear

import com.advguard.app.data.TrackStore
import com.advguard.app.sync.TrackReceiverService
import com.advguard.app.sync.WearSync

/** No relógio: recebe percursos enviados pela app do telemóvel ("Enviar para o relógio"). */
class RouteReceiver : TrackReceiverService() {
    override val acceptPath = WearSync.PATH_ROUTE
    override val idPrefix = TrackStore.PREFIX_IMPORTED

    override fun onReceived(name: String, id: String) {
        WatchAlarm(this).apply { tick(); release() }
    }
}
