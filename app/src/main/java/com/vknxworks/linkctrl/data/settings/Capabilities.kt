package com.vknxworks.linkctrl.data.settings

/** The packet types this phone takes and sends, from what's turned on (as LinkCtrl for Linux, minus SFTP). */
fun capabilities(p: AppSettings): Pair<List<String>, List<String>> {
    val inc = mutableListOf("kdeconnect.ping", "kdeconnect.battery", "kdeconnect.mpris", "kdeconnect.runcommand", "kdeconnect.systemvolume", "kdeconnect.mousepad.keyboardstate")
    val out = mutableListOf("kdeconnect.ping", "kdeconnect.findmyphone.request", "kdeconnect.share.request", "kdeconnect.share.request.update")
    if (p.battery) out += "kdeconnect.battery"
    if (p.clipboardReceive) inc += listOf("kdeconnect.clipboard", "kdeconnect.clipboard.connect")
    if (p.clipboardSend) out += listOf("kdeconnect.clipboard", "kdeconnect.clipboard.connect")
    if (p.shareReceive) inc += listOf("kdeconnect.share.request", "kdeconnect.share.request.update")
    if (p.findMyPhone) inc += "kdeconnect.findmyphone.request"
    if (p.notifReceive) {
        inc += "kdeconnect.notification"
        out += listOf("kdeconnect.notification.request", "kdeconnect.notification.action", "kdeconnect.notification.reply")
    }
    if (p.notifSend) {
        inc += listOf("kdeconnect.notification.request", "kdeconnect.notification.action", "kdeconnect.notification.reply")
        out += "kdeconnect.notification"
    }
    if (p.mprisControl) out += "kdeconnect.mpris.request"
    if (p.mprisExpose) {
        inc += "kdeconnect.mpris.request"
        out += "kdeconnect.mpris"
    }
    if (p.runCommands) out += "kdeconnect.runcommand.request"
    if (p.remoteInput) out += listOf("kdeconnect.mousepad.request", "kdeconnect.presenter")
    out += "kdeconnect.systemvolume.request"
    if (p.volumeExpose) {
        inc += "kdeconnect.systemvolume.request"
        out += "kdeconnect.systemvolume"
    }
    if (p.sms) {
        inc += listOf("kdeconnect.sms.request", "kdeconnect.sms.request_conversations", "kdeconnect.sms.request_conversation")
        out += "kdeconnect.sms.messages"
    }
    if (p.telephony) {
        inc += "kdeconnect.telephony.request_mute"
        out += "kdeconnect.telephony"
    }
    if (p.contacts) {
        inc += listOf("kdeconnect.contacts.request_all_uids_timestamps", "kdeconnect.contacts.request_vcards_by_uid")
        out += listOf("kdeconnect.contacts.response_uids_timestamps", "kdeconnect.contacts.response_vcards")
    }
    if (p.connectivity) {
        inc += "kdeconnect.connectivity_report.request"
        out += "kdeconnect.connectivity_report"
    }
    return inc.distinct().sorted() to out.distinct().sorted()
}
