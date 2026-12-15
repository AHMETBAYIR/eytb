package dev.eytb.playback

/**
 * **Arka planda oynatma düğmesi — yalnız ses** (ticket 84, ADR-0013).
 *
 * Karar tablosu tek yerde ve Android'siz: düğme açıkken video izi kapanır, oynatıcıdan
 * çıkış/uygulamanın arka plana düşmesi oynatmayı durdurmaz; ikinci basışta aynı videonun
 * görüntüsü geri gelir. Bütçe/pencere bitince ya da video bitince oynatma durur ve
 * bildirim kalkar. Bayrak **oynatma başına**dır: kalıcı değildir, her yeni video/oynatma
 * başında kapalıdır.
 *
 * Fikir (kod değil): Flow `player/AudioOnlyMode.kt` ve `player/BackgroundPlaybackPolicy.kt`
 * aynı ayrımı bir `AudioOnlyMode` bayrağı + video izini kapatma ile kuruyor; buradaki
 * kararlar eytb'nin tek-bayrak/oynatma-başına kuralına göre sadeleştirildi.
 */
class BackgroundAudioMode {

    @Volatile
    var active: Boolean = false
        private set

    /** Video izi kapatılmalı mı? Açıkken yalnız ses çalar. */
    val videoDisabled: Boolean get() = active

    /** Uygulama arka plana düşünce oynatma sürebilir mi? */
    val backgroundAllowed: Boolean get() = active

    fun set(active: Boolean) {
        this.active = active
    }

    /** Düğme: aç/kapa. Dönüş = yeni durum. */
    fun toggle(): Boolean {
        active = !active
        return active
    }

    /** Yeni video/oynatma başı: düğme yeniden kapalıdır (kalıcı değil). */
    fun reset() {
        active = false
    }

    /** Oynatıcı ekranından çıkış: bağlantı yalnız bırakılır mı, durdurulup bırakılır mı? */
    fun onLeavePlayer(): PlayerExitAction =
        if (active) PlayerExitAction.ReleaseConnection else PlayerExitAction.StopAndRelease

    /** Uygulamanın tamamı arka plana düştü (`ProcessLifecycleOwner.onStop`). */
    fun onAppBackgrounded(): BackgroundAction =
        if (active) BackgroundAction.KeepPlaying else BackgroundAction.StopAndClearNotification

    /**
     * Bütçe/program penceresi bitti ya da kapı reddetti: oynatma durur, bildirim kalkar,
     * düğme sıfırlanır.
     */
    fun onEnforcementStop(): BackgroundAction {
        active = false
        return BackgroundAction.StopAndClearNotification
    }

    /**
     * Video bitti: arka planda yalnız ses modundaysa oynatma tamamen durur; otomatik
     * oynatma/kuyruk ilerlemesi yoktur. Normal modda mevcut davranış (kuyruk) korunur.
     */
    fun onVideoEnded(): VideoEndedAction {
        if (!active) return VideoEndedAction.Normal
        active = false
        return VideoEndedAction.StopAndClearNotification
    }

    companion object {
        /** Bildirimde bulunması gereken eylemler: varsayılan oynat/duraklat + durdur. */
        val NOTIFICATION_BUTTONS: List<NotificationButton> =
            listOf(NotificationButton.PAUSE, NotificationButton.STOP)

        /** Bildirimdeki durdur düğmesinin etiketi (Türkçe UI). */
        const val STOP_BUTTON_LABEL: String = "Durdur"
    }
}

enum class PlayerExitAction { ReleaseConnection, StopAndRelease }

enum class BackgroundAction { KeepPlaying, StopAndClearNotification }

enum class VideoEndedAction { Normal, StopAndClearNotification }

enum class NotificationButton { PAUSE, STOP }
