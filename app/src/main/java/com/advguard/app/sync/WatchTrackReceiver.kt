package com.advguard.app.sync

/** No telemóvel: recebe as voltas gravadas no relógio. Ficam na lista com o id a começar por "rel_". */
class WatchTrackReceiver : TrackReceiverService() {
    override val acceptPath = WearSync.PATH_TRACK
    override val idPrefix = "rel_"
}
