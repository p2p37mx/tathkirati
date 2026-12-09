package com.tathkirati.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.car.app.notification.CarAppExtender
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan

/** حساب أوقات الصلاة لمدينة الموصل (نفس حساب تطبيق مواعيد الصلاة) */
object Prayer {
    private const val LAT = 36.34
    private const val LNG = 43.13
    private const val TZ = 3.0
    val ZONE: ZoneId = ZoneId.of("Asia/Baghdad")

    /** الصلوات الخمس: رقمها بجدول الحساب + اسمها */
    val PRAYERS = listOf(0 to "الفجر", 2 to "الظهر", 3 to "العصر", 4 to "المغرب", 5 to "العشاء")

    private const val D2R = Math.PI / 180.0

    private fun fix(a: Double, b: Double): Double {
        val r = a - b * floor(a / b)
        return if (r < 0) r + b else r
    }

    private fun julian(y0: Int, m0: Int, d: Int): Double {
        var y = y0
        var m = m0
        if (m <= 2) { y -= 1; m += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4.0)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + d + b - 1524.5
    }

    private fun sunPos(jd: Double): DoubleArray {
        val dd = jd - 2451545.0
        val g = fix(357.529 + 0.98560028 * dd, 360.0)
        val q = fix(280.459 + 0.98564736 * dd, 360.0)
        val l = fix(q + 1.915 * sin(g * D2R) + 0.020 * sin(2 * g * D2R), 360.0)
        val e = 23.439 - 0.00000036 * dd
        val ra = atan2(cos(e * D2R) * sin(l * D2R), cos(l * D2R)) / D2R / 15.0
        val eqt = q / 15.0 - fix(ra, 24.0)
        val decl = asin(sin(e * D2R) * sin(l * D2R)) / D2R
        return doubleArrayOf(decl, eqt)
    }

    /** أوقات اليوم بالساعات (رابطة العالم الإسلامي، عصر شافعي) */
    private fun hours(date: LocalDate): DoubleArray {
        val fajrAngle = 18.0
        val ishaAngle = 17.0
        val jd = julian(date.year, date.monthValue, date.dayOfMonth) - LNG / (15.0 * 24.0)

        fun mid(t: Double): Double = fix(12 - sunPos(jd + t)[1], 24.0)
        fun angleTime(angle: Double, t: Double, ccw: Boolean): Double {
            val decl = sunPos(jd + t)[0]
            val noon = mid(t)
            var x = (-sin(angle * D2R) - sin(decl * D2R) * sin(LAT * D2R)) /
                (cos(decl * D2R) * cos(LAT * D2R))
            if (x > 1) x = 1.0
            if (x < -1) x = -1.0
            val tt = acos(x) / D2R / 15.0
            return if (ccw) noon - tt else noon + tt
        }
        fun asr(t: Double): Double {
            val decl = sunPos(jd + t)[0]
            val a = -atan(1.0 / (1 + tan(abs(LAT - decl) * D2R))) / D2R
            return angleTime(a, t, false)
        }

        var t = doubleArrayOf(5.0, 6.0, 12.0, 13.0, 18.0, 18.0)
        repeat(2) {
            val p = DoubleArray(6) { t[it] / 24.0 }
            t = doubleArrayOf(
                angleTime(fajrAngle, p[0], true),
                angleTime(0.833, p[1], true),
                mid(p[2]),
                asr(p[3]),
                angleTime(0.833, p[4], false),
                angleTime(ishaAngle, p[5], false)
            )
        }
        val adj = TZ - LNG / 15.0
        return DoubleArray(6) { t[it] + adj }
    }

    /** وقت صلاة معينة (رقمها بالجدول) بهذا اليوم، مع تعديلك اليدوي بالدقايق */
    fun time(c: Context, date: LocalDate, idx: Int): Long {
        val base = date.atStartOfDay(ZONE).toInstant().toEpochMilli()
        val minutes = (hours(date)[idx] * 60.0).roundToLong() + Prefs.adhanOffset(c, idx)
        return base + minutes * 60_000L
    }

    fun today(): LocalDate = Instant.now().atZone(ZONE).toLocalDate()

    /** الأذان الجاي بعد هالوقت: (رقم الصلاة، اسمها، وقتها) */
    fun next(c: Context, from: Long): Triple<Int, String, Long> {
        var date = Instant.ofEpochMilli(from).atZone(ZONE).toLocalDate().minusDays(1)
        repeat(3) {
            for ((idx, name) in PRAYERS) {
                val t = time(c, date, idx)
                if (t > from) return Triple(idx, name, t)
            }
            date = date.plusDays(1)
        }
        return Triple(0, "الفجر", from + 86_400_000L)
    }

    fun fmt(ms: Long): String {
        val z = Instant.ofEpochMilli(ms).atZone(ZONE)
        val h = z.hour
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format(java.util.Locale.US, "%d:%02d %s", h12, z.minute, if (h < 12) "ص" else "م")
    }
}

/** ينبهك بوقت الأذان إذا إنت بالسيارة */
object AdhanAlarm {
    const val FIRE = "adhan_fire"

    private fun pending(c: Context): PendingIntent {
        val i = Intent(c, AdhanReceiver::class.java).setAction(FIRE).setData(Uri.parse("tathkirati://adhan"))
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** يضبط منبه الأذان الجاي (أو يلغيه إذا الميزة مطفية) */
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val p = pending(c)
        am.cancel(p)
        if (!Prefs.adhanCar(c)) return
        val (idx, name, t) = Prayer.next(c, System.currentTimeMillis() + 1000)
        val i = Intent(c, AdhanReceiver::class.java).setAction(FIRE).setData(Uri.parse("tathkirati://adhan"))
            .putExtra("name", name).putExtra("idx", idx)
        val pi = PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
        }
    }

    /** هل إنت بالسيارة هسه؟ أندرويد أوتو شغال، أو بلوتوث الكيا متصل */
    fun inCar(c: Context): Boolean {
        val state = CarWatch.carState(c)
        if (state == 1 || state == 2) return true
        if (!Prefs.inCar(c)) return false
        // تأكيد إضافي: لازم يكون أكو جهاز صوت بلوتوث متصل فعلًا
        return try {
            val a = BluetoothAdapter.getDefaultAdapter() ?: return true
            a.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED ||
                a.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
        } catch (_: SecurityException) {
            true
        }
    }

    fun announce(c: Context, name: String) {
        val text = "حان الآن موعد أذان $name"
        Notifier.ensureChannel(c)
        val car = CarAppExtender.Builder()
            .setContentTitle("🕌 أذان $name")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notif)
            .setImportance(NotificationManagerCompat.IMPORTANCE_HIGH)
            .build()
        val n = NotificationCompat.Builder(c, "reminders")
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("🕌 أذان $name")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .extend(car)
            .build()
        try { NotificationManagerCompat.from(c).notify(779, n) } catch (_: SecurityException) {}
        val i = Intent(c, AnnounceService::class.java).putExtra("text", text).putExtra("dua", false)
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        } catch (_: Exception) {
            Speaker.speak(c, text) {}
        }
    }
}

class AdhanReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val name = i.getStringExtra("name")
        if (name != null && Prefs.adhanCar(c) && AdhanAlarm.inCar(c)) AdhanAlarm.announce(c, name)
        AdhanAlarm.schedule(c) // الأذان الجاي
    }
}
