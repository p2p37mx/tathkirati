package com.tathkirati.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.car.app.notification.CarAppExtender
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import java.util.Locale

/**
 * يعرف شوكت التلفون اتصل بالسيارة:
 * 1) البلوتوث اتصل بجهاز اسمه يحتوي "Kia" (يتغير من الإعدادات)
 * 2) بعدها يتأكد من أندرويد أوتو نفسه إذا اشتغل، ويقرا القائمة
 */
object CarWatch {
    const val CHECK = "car_check"
    private const val THROTTLE = 15 * 60_000L // ما يعيد أكثر من مرة كل ربع ساعة
    private const val NOTIF_ID = 777

    /** 2 = أندرويد أوتو متصل، 1 = سيارة بنظام أندرويد، 0 = مو متصل، null = ما نعرف */
    fun carState(c: Context): Int? = try {
        c.contentResolver.query(
            Uri.parse("content://androidx.car.app.connection"),
            arrayOf("CarConnectionState"), null, null, null
        )?.use { cur ->
            if (cur.moveToFirst()) cur.getInt(cur.getColumnIndexOrThrow("CarConnectionState")) else null
        }
    } catch (_: Exception) {
        null
    }

    fun isCarDevice(c: Context, d: BluetoothDevice?): Boolean {
        if (d == null) return false
        val name = try { d.name } catch (_: SecurityException) { null } ?: return false
        val want = Prefs.carName(c).trim()
        return want.isNotEmpty() && name.contains(want, ignoreCase = true)
    }

    /** يفحص بعد شوية لأن أندرويد أوتو ياخذ وقت لحد ما يشتغل */
    fun scheduleCheck(c: Context, attempt: Int, delayMs: Long) {
        val i = Intent(c, CarCheckReceiver::class.java).setAction(CHECK).putExtra("attempt", attempt)
        val p = PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val at = System.currentTimeMillis() + delayMs
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        }
    }

    /** يقرا القائمة (إشعار + صوت). force = تجاهل حد الربع ساعة */
    fun announce(c: Context, force: Boolean = false): Boolean {
        val text = Items.announcement(c)
        val dua = Prefs.duaEnabled(c) && Prefs.duaUri(c) != null
        if (text == null && !dua) return false
        // الرسالة تنرسل كل مرة تتصل بالسيارة (حتى تطلع بشاشة أوتو)، بس الصوت مرة كل ربع ساعة
        if (text != null) {
            NotificationManagerCompat.from(c).cancel(NOTIF_ID)
            showNotification(c, text)
        }
        val now = System.currentTimeMillis()
        if (!force && now - Prefs.lastAnnounce(c) < THROTTLE) return true
        val say = if (Prefs.speak(c)) text else null
        if (say == null && !dua) return true
        Prefs.setLastAnnounce(c, now)
        val i = Intent(c, AnnounceService::class.java).putExtra("text", say).putExtra("dua", dua)
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        } catch (_: Exception) {
            if (say != null) Speaker.speak(c, say) {}
        }
        return true
    }

    fun showNotification(c: Context, text: String, quiet: Boolean = false) {
        Notifier.ensureChannel(c)
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val me = Person.Builder().setName("أنا").build()
        val sender = Person.Builder().setName("لا تنسى").setKey("tathkirati-list").build()
        val style = NotificationCompat.MessagingStyle(me)
            .setGroupConversation(false)
            .addMessage(text, System.currentTimeMillis(), sender)
        // أزرار حتى أندرويد أوتو يعرضها بشاشة الرسائل: «تم» + رد صوتي يضيف غرض للقائمة
        fun pi(act: String, mutable: Boolean): PendingIntent {
            val flag = if (!mutable) PendingIntent.FLAG_IMMUTABLE else if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(
                c, 0, Intent(c, ListActionReceiver::class.java).setAction(act),
                PendingIntent.FLAG_UPDATE_CURRENT or flag
            )
        }
        val readAction = NotificationCompat.Action.Builder(R.drawable.ic_check, "تم", pi(ListActionReceiver.READ, false))
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
        val replyAction = NotificationCompat.Action.Builder(R.drawable.ic_notif, "ضيف غرض", pi(ListActionReceiver.REPLY, true))
            .addRemoteInput(androidx.core.app.RemoteInput.Builder("reply").setLabel("شنو تريد تضيف؟").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()
        val car = CarAppExtender.Builder()
            .setContentTitle("لا تنسى 🛒")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notif)
            .setImportance(NotificationManagerCompat.IMPORTANCE_HIGH)
            .build()
        val n = NotificationCompat.Builder(c, "reminders")
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("لا تنسى 🛒")
            .setContentText(text)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(quiet)
            .addAction(replyAction)
            .addInvisibleAction(readAction)
            .extend(car)
            .build()
        try {
            NotificationManagerCompat.from(c).notify(NOTIF_ID, n)
        } catch (_: SecurityException) {
        }
    }
}

/** أزرار إشعار القائمة: «تم» يخفيه، والرد (حتى بالصوت من السيارة) يضيف أغراض */
class ListActionReceiver : BroadcastReceiver() {
    companion object {
        const val READ = "list_read"
        const val REPLY = "list_reply"
    }

    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            READ -> NotificationManagerCompat.from(c).cancel(777)
            REPLY -> {
                val said = androidx.core.app.RemoteInput.getResultsFromIntent(i)?.getCharSequence("reply")?.toString().orEmpty()
                val n = Items.add(c, said)
                val list = Items.announcement(c) ?: "القائمة فارغة"
                CarWatch.showNotification(c, if (n > 0) "انضاف ✓ $said\n$list" else list, quiet = true)
            }
        }
    }
}

/** البلوتوث اتصل بجهاز */
class CarBtReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        @Suppress("DEPRECATION")
        val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        if (!CarWatch.isCarDevice(c, d)) return
        val connected = when (i.action) {
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> false
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                val st = i.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                if (st == BluetoothProfile.STATE_DISCONNECTED) false
                else if (st == BluetoothProfile.STATE_CONNECTED) true
                else return
            }
            else -> true
        }
        Prefs.setInCar(c, connected) // حتى تنبيه الأذان يعرف إنك بالسيارة
        if (connected && Prefs.carEnabled(c)) CarWatch.scheduleCheck(c, 1, 15_000)
    }
}

/** يفحص إذا أندرويد أوتو اشتغل، وإذا بعد ينطيه وقت */
class CarCheckReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (!Prefs.carEnabled(c)) return
        val attempt = i.getIntExtra("attempt", 1)
        when (CarWatch.carState(c)) {
            0 -> {
                if (attempt < 12) CarWatch.scheduleCheck(c, attempt + 1, 15_000)
                else if (attempt < 100) CarWatch.announce(c) // البلوتوث متصل بالكيا، نقرا حتى لو أوتو ما اشتغل
            }
            2 -> {
                CarWatch.announce(c)
                // مرة ثانية بعد دقيقة حتى إذا شاشة الرسائل ما كانت جاهزة
                if (attempt < 100) CarWatch.scheduleCheck(c, 100, 60_000)
            }
            else -> CarWatch.announce(c)
        }
    }
}

/** يقرا النص بصوت (يطلع من سماعات السيارة) */
object Speaker {
    private var tts: TextToSpeech? = null

    fun speak(c: Context, text: String, onDone: () -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val am = c.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs).build()
        var finished = false
        val finish = {
            main.post {
                if (!finished) {
                    finished = true
                    try { am?.abandonAudioFocusRequest(focus) } catch (_: Exception) {}
                    tts?.shutdown(); tts = null
                    onDone()
                }
            }
        }
        tts?.shutdown()
        tts = TextToSpeech(c.applicationContext) { status ->
            val t = tts
            if (status != TextToSpeech.SUCCESS || t == null) finish() else {
            t.language = Locale("ar")
            t.setAudioAttributes(attrs)
            t.setSpeechRate(0.95f)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { finish() }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { finish() }
            })
            try { am?.requestAudioFocus(focus) } catch (_: Exception) {}
            // تأخير بسيط حتى السيارة تجهز الصوت
            main.postDelayed({ t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "list") }, 800)
            }
        }
        main.postDelayed({ finish() }, 60_000)
    }
}

/** خدمة قصيرة تقرا القائمة وتطفي */
class AnnounceService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ch = "announce"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(ch, "القراءة بالصوت", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val n: Notification = NotificationCompat.Builder(this, ch)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("🔊 دعاء الركوب والقائمة…")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        startForeground(778, n)
        val text = intent?.getStringExtra("text")
        val dua = intent?.getBooleanExtra("dua", false) == true
        val afterDua = {
            if (text.isNullOrBlank()) stopSelf()
            else Speaker.speak(this, text) { stopSelf() }
        }
        if (dua) DuaPlayer.play(this) { afterDua() } else afterDua()
        return START_NOT_STICKY
    }
}

/** يشغّل ملف دعاء الركوب الي اختاره المستخدم، وبعد ما يخلص ينادي onDone */
object DuaPlayer {
    private var player: android.media.MediaPlayer? = null

    fun stop() {
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    fun play(c: Context, onDone: () -> Unit) {
        val uri = Prefs.duaUri(c)?.let { Uri.parse(it) }
        if (uri == null) { onDone(); return }
        val main = Handler(Looper.getMainLooper())
        val am = c.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        // يوقف الأغاني مؤقتًا لحد ما يخلص الدعاء
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).build()
        var finished = false
        val finish = {
            main.post {
                if (!finished) {
                    finished = true
                    stop()
                    try { am?.abandonAudioFocusRequest(focus) } catch (_: Exception) {}
                    onDone()
                }
            }
        }
        stop()
        try {
            val mp = android.media.MediaPlayer()
            player = mp
            mp.setAudioAttributes(attrs)
            mp.setDataSource(c.applicationContext, uri)
            mp.setOnPreparedListener {
                try { am?.requestAudioFocus(focus) } catch (_: Exception) {}
                it.start()
            }
            mp.setOnCompletionListener { finish() }
            mp.setOnErrorListener { _, _, _ -> finish(); true }
            mp.prepareAsync()
        } catch (_: Exception) {
            finish()
        }
        main.postDelayed({ finish() }, 10 * 60_000L) // أمان: أقصى شي 10 دقايق
    }
}
