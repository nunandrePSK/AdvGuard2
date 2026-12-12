package com.advguard.app.safety

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Botão "ESTOU BEM" da notificação: cancela o pedido de ajuda. */
class ImOkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Emergency.cancel()
    }
}
