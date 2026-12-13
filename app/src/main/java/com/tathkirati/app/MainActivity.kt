package com.tathkirati.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** الواجهة الجديدة: قائمة «لا تنسى» تنقرا لما تركب السيارة */
class MainActivity : Activity() {
    private val blue = Color.parseColor("#1E5BD8")
    private val indigo = Color.parseColor("#4338CA")
    private val bg = Color.parseColor("#F3F5FB")
    private val dark = Color.parseColor("#141B2D")
    private val grey = Color.parseColor("#7A8296")
    private val green = Color.parseColor("#16A34A")
    private val line = Color.parseColor("#E8EBF3")

    private lateinit var countText: TextView
    private lateinit var subText: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var input: EditText
    private lateinit var carNameText: TextView
    private lateinit var duaText: TextView
    private lateinit var adhanBox: LinearLayout
    private val PICK_DUA = 42
    private val PICK_MORNING = 43
    private val PICK_EVENING = 44
    private val adhkarTexts = mutableMapOf<String, TextView>()
    private val refresh: () -> Unit = { render() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(Color.WHITE, 20)
        elevation = dp(1).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(14)) }
    }

    private fun tv(s: String, size: Float, color: Int = dark, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun pill(s: String, fg: Int, bgc: Int, onClick: () -> Unit) = TextView(this).apply {
        text = s; textSize = 15f; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = rounded(bgc, 14)
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Prefs.classic(this)) {
            startActivity(Intent(this, ClassicActivity::class.java)); finish(); return
        }
        window.statusBarColor = blue
        Notifier.ensureChannel(this)
        askPermissions()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }

        // ===== الرأس =====
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(22))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(blue, indigo)).apply {
                cornerRadius = dp(24).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(16)) }
        }
        header.addView(tv("لا تنسى 🛒", 28f, Color.WHITE, true))
        countText = tv("", 17f, Color.WHITE, true).apply { setPadding(0, dp(10), 0, 0) }
        subText = tv("", 14f, Color.parseColor("#DCE4FF")).apply { setPadding(0, dp(2), 0, 0) }
        header.addView(countText)
        header.addView(subText)
        root.addView(header)

        // ===== الإضافة =====
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = rounded(Color.WHITE, 18)
            elevation = dp(1).toFloat()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, dp(6)) }
        }
        input = EditText(this).apply {
            hint = "شنو تحتاج؟ مثلًا: بصل، طماطة، خبز"
            textSize = 16f
            background = null
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { addFromInput(); true } else false }
        }
        addRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        addRow.addView(TextView(this).apply {
            text = "+"; textSize = 26f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(blue) }
            setOnClickListener { addFromInput() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(addRow)
        root.addView(tv("تكدر تكتب أكثر من غرض بنفس الوقت وتفصلهم بفاصلة", 12.5f, grey).apply {
            setPadding(dp(8), 0, dp(8), dp(14))
        })

        // ===== القائمة =====
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(listBox)

        // ===== السيارة =====
        val car = card()
        car.addView(tv("🚗 السيارة", 18f, dark, true).apply { setPadding(0, 0, 0, dp(6)) })
        car.addView(switchRow("ذكرني لما أركب السيارة", "يقرا القائمة لما يتصل التلفون بالسيارة", Prefs.carEnabled(this)) {
            Prefs.setCarEnabled(this, it); render()
        })
        car.addView(divider())
        car.addView(switchRow("اقرأها بالصوت", "تطلع من سماعات السيارة", Prefs.speak(this)) { Prefs.setSpeak(this, it) })
        car.addView(divider())
        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { editCarName() }
        }
        val nameInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        nameInfo.addView(tv("اسم بلوتوث السيارة", 16f, dark))
        carNameText = tv("", 13f, grey)
        nameInfo.addView(carNameText)
        nameRow.addView(nameInfo, LinearLayout.LayoutParams(0, -2, 1f))
        nameRow.addView(tv("تغيير", 14f, blue, true))
        car.addView(nameRow)
        car.addView(pill("🔊 جرّب هسه — اقرالي القائمة", blue, Color.parseColor("#E6EDFB")) {
            if (!CarWatch.announce(this, force = true)) Toast.makeText(this, "القائمة فارغة وماكو دعاء — ضيف أغراض أو اختار ملف الدعاء", Toast.LENGTH_SHORT).show()
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) } })
        root.addView(car)

        // ===== دعاء الركوب =====
        val duaCard = card()
        duaCard.addView(tv("🤲 دعاء الركوب", 18f, dark, true).apply { setPadding(0, 0, 0, dp(6)) })
        duaCard.addView(switchRow("شغّل الدعاء لما أركب", "يشتغل الدعاء أول، وبعده يقرالك القائمة", Prefs.duaEnabled(this)) {
            Prefs.setDuaEnabled(this, it)
        })
        duaCard.addView(divider())
        val duaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { pickDua() }
        }
        val duaInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        duaInfo.addView(tv("ملف الصوت", 16f, dark))
        duaText = tv("", 13f, grey)
        duaInfo.addView(duaText)
        duaRow.addView(duaInfo, LinearLayout.LayoutParams(0, -2, 1f))
        duaRow.addView(tv("اختيار", 14f, blue, true))
        duaCard.addView(duaRow)
        val duaBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        duaBtns.addView(pill("▶ جرّب الدعاء", blue, Color.parseColor("#E6EDFB")) {
            if (Prefs.duaUri(this) == null) pickDua() else DuaPlayer.play(this) {}
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        duaBtns.addView(pill("⏹ إيقاف", grey, Color.parseColor("#E9ECF3")) { DuaPlayer.stop() },
            LinearLayout.LayoutParams(0, -2, 1f))
        duaCard.addView(duaBtns)
        root.addView(duaCard)

        // ===== أذكار الصباح والمساء =====
        val adhkarCard = card()
        adhkarCard.addView(tv("📿 أذكار الصباح والمساء", 18f, dark, true).apply { setPadding(0, 0, 0, dp(6)) })
        adhkarCard.addView(switchRow("شغّل الأذكار بعد دعاء الركوب", "كل وحدة مرة وحدة باليوم", Prefs.adhkarEnabled(this)) {
            Prefs.setAdhkarEnabled(this, it)
        })
        listOf(
            Triple(Adhkar.MORNING, "☀️ أذكار الصباح", "من 8:00 الصبح لحد 11:59 الظهر"),
            Triple(Adhkar.EVENING, "🌙 أذكار المساء", "من 4:00 العصر لحد 11:00 بالليل"),
        ).forEach { (kind, title, hours) ->
            adhkarCard.addView(divider())
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
                setOnClickListener { pickAudio(if (kind == Adhkar.MORNING) PICK_MORNING else PICK_EVENING) }
            }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(tv(title, 16f, dark))
            info.addView(tv(hours, 12.5f, grey))
            val nameTv = tv("", 13f, blue)
            adhkarTexts[kind] = nameTv
            info.addView(nameTv)
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(tv("▶", 18f, blue, true).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setOnClickListener {
                    val u = Prefs.adhkarUri(this@MainActivity, kind)
                    if (u == null) pickAudio(if (kind == Adhkar.MORNING) PICK_MORNING else PICK_EVENING)
                    else DuaPlayer.playUri(this@MainActivity, u) {}
                }
            })
            row.addView(tv("اختيار", 14f, blue, true))
            adhkarCard.addView(row)
        }
        adhkarCard.addView(pill("⏹ إيقاف", grey, Color.parseColor("#E9ECF3")) { DuaPlayer.stop() }
            .apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) } })
        root.addView(adhkarCard)

        // ===== الأذان بالسيارة =====
        val adhan = card()
        adhan.addView(tv("🕌 الأذان بالسيارة", 18f, dark, true).apply { setPadding(0, 0, 0, dp(6)) })
        adhan.addView(switchRow("نبهني بوقت الأذان", "إذا إنت بالسيارة يگولك «حان الآن موعد أذان…»", Prefs.adhanCar(this)) {
            Prefs.setAdhanCar(this, it); AdhanAlarm.schedule(this)
        })
        adhan.addView(tv("أوقات اليوم بالموصل — عدّل بالدقيقة إذا أكو فرق", 13f, grey).apply { setPadding(0, dp(4), 0, dp(4)) })
        adhanBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        adhan.addView(adhanBox)
        adhan.addView(pill("🔊 جرّب تنبيه الأذان", blue, Color.parseColor("#E6EDFB")) {
            val (_, name, _) = Prayer.next(this, System.currentTimeMillis())
            AdhanAlarm.announce(this, name)
        }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) } })
        root.addView(adhan)
        renderAdhan()
        AdhanAlarm.schedule(this)

        // ===== التحديث =====
        val upd = card()
        upd.addView(tv("⬆️ التحديث", 18f, dark, true).apply { setPadding(0, 0, 0, dp(4)) })
        upd.addView(tv("النسخة المنصّبة: ${Updater.installedName(this)} (بناء ${Updater.installedBuild(this)})", 13f, grey))
        upd.addView(pill("تحقق من التحديث", Color.WHITE, blue) { checkUpdate() }
            .apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) } })
        root.addView(upd)

        // ===== رجوع للواجهة القديمة =====
        root.addView(tv("↩︎ الواجهة القديمة (تذكيرات بالوقت)", 14f, grey).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener {
                Prefs.setClassic(this@MainActivity, true)
                startActivity(Intent(this@MainActivity, ClassicActivity::class.java))
                finish()
            }
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(bg)
            addView(root)
        })
    }

    override fun onStart() {
        super.onStart()
        if (!::listBox.isInitialized) return
        Store.listeners += refresh
        render()
    }

    override fun onStop() {
        Store.listeners -= refresh
        super.onStop()
    }

    private fun askPermissions() {
        val need = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.BLUETOOTH_CONNECT
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(line)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
    }

    private fun switchRow(title: String, sub: String, on: Boolean, change: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(tv(title, 16f, dark))
        info.addView(tv(sub, 13f, grey))
        row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Switch(this).apply {
            isChecked = on
            setOnCheckedChangeListener { _, v -> change(v) }
        })
        return row
    }

    private fun renderAdhan() {
        adhanBox.removeAllViews()
        val today = Prayer.today()
        Prayer.PRAYERS.forEach { (idx, name) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            row.addView(tv(name, 16f, dark, true), LinearLayout.LayoutParams(dp(64), -2))
            row.addView(tv(Prayer.fmt(Prayer.time(this, today, idx)), 16f, dark), LinearLayout.LayoutParams(0, -2, 1f))
            val off = Prefs.adhanOffset(this, idx)
            fun step(label: String, d: Int) = TextView(this).apply {
                text = label; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
                setTextColor(blue); background = rounded(Color.parseColor("#E6EDFB"), 10)
                setOnClickListener {
                    Prefs.setAdhanOffset(this@MainActivity, idx, Prefs.adhanOffset(this@MainActivity, idx) + d)
                    renderAdhan(); AdhanAlarm.schedule(this@MainActivity)
                }
            }
            row.addView(step("−", -1), LinearLayout.LayoutParams(dp(36), dp(36)))
            row.addView(tv(if (off > 0) "+$off" else "$off", 14f, if (off == 0) grey else blue, true).apply {
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(40), -2))
            row.addView(step("+", 1), LinearLayout.LayoutParams(dp(36), dp(36)))
            adhanBox.addView(row)
        }
    }

    private fun checkUpdate() {
        val wait = AlertDialog.Builder(this).setMessage("دا أتحقق…").setCancelable(true).show()
        Updater.check { r, err ->
            wait.dismiss()
            when {
                r == null -> Toast.makeText(this, err ?: "صار خطأ", Toast.LENGTH_LONG).show()
                r.build <= Updater.installedBuild(this) ->
                    Toast.makeText(this, "عندك آخر نسخة ✓", Toast.LENGTH_SHORT).show()
                else -> AlertDialog.Builder(this)
                    .setTitle("أكو تحديث جديد 🎉")
                    .setMessage("النسخة ${r.tag} — الحجم ${r.size / 1024 / 1024} MB تقريبًا. تنزّلها هسه؟")
                    .setPositiveButton("نزّل") { _, _ -> download(r) }
                    .setNegativeButton("بعدين", null)
                    .show()
            }
        }
    }

    private fun download(r: Updater.Release) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this, "اسمح لـ «تذكيراتي» بتثبيت التطبيقات وارجع دوس تحديث", Toast.LENGTH_LONG).show()
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        val pct = tv("0%", 22f, blue, true).apply { gravity = Gravity.CENTER }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(16), dp(24), dp(8))
            addView(pct); addView(bar)
        }
        val dlg = AlertDialog.Builder(this).setTitle("دا ينزّل التحديث…").setView(box).setCancelable(false).show()
        Updater.install(this, r, onProgress = { p ->
            bar.progress = p; pct.text = "$p%"
            if (p >= 100) { dlg.setTitle("خلص التنزيل — وافق على التثبيت"); dlg.setCancelable(true) }
        }, onError = { e ->
            dlg.dismiss(); Toast.makeText(this, e, Toast.LENGTH_LONG).show()
        })
    }

    private fun pickDua() = pickAudio(PICK_DUA)

    private fun pickAudio(code: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*"))
        }
        try {
            startActivityForResult(i, code)
        } catch (_: Exception) {
            Toast.makeText(this, "ما كدرت أفتح الملفات", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode !in listOf(PICK_DUA, PICK_MORNING, PICK_EVENING) || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        var name = "دعاء الركوب"
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
        } catch (_: Exception) {
        }
        when (requestCode) {
            PICK_MORNING -> { Prefs.setAdhkar(this, Adhkar.MORNING, uri.toString(), name); Prefs.setAdhkarLastDay(this, Adhkar.MORNING, "") }
            PICK_EVENING -> { Prefs.setAdhkar(this, Adhkar.EVENING, uri.toString(), name); Prefs.setAdhkarLastDay(this, Adhkar.EVENING, "") }
            else -> { Prefs.setDua(this, uri.toString(), name); Prefs.setDuaEnabled(this, true) }
        }
        Toast.makeText(this, "انحفظ ✓ $name", Toast.LENGTH_SHORT).show()
        render()
    }

    private fun addFromInput() {
        val n = Items.add(this, input.text.toString())
        if (n > 0) input.setText("")
    }

    private fun editCarName() {
        val e = EditText(this).apply { setText(Prefs.carName(this@MainActivity)); setSelection(text.length) }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e) }
        AlertDialog.Builder(this)
            .setTitle("اسم بلوتوث السيارة")
            .setMessage("يكفي جزء من الاسم، مثل Kia")
            .setView(box)
            .setPositiveButton("حفظ") { _, _ ->
                Prefs.setCarName(this, e.text.toString().trim().ifEmpty { "Kia" }); render()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun render() {
        val all = Items.all(this)
        val pending = all.filter { !it.done }
        val done = all.filter { it.done }

        countText.text = if (pending.isEmpty()) "ماكو شي ناقص 👌" else "عندك ${pending.size} ${if (pending.size == 1) "غرض" else "أغراض"} لا تنساها"
        subText.text = if (Prefs.carEnabled(this)) "راح أقرالك ياها لما تركب الـ ${Prefs.carName(this)} 🚗" else "التذكير بالسيارة مطفي"
        carNameText.text = Prefs.carName(this)
        duaText.text = Prefs.duaName(this) ?: "ما مختار ملف بعد — دوس حتى تختار"
        adhkarTexts.forEach { (k, v) -> v.text = Prefs.adhkarName(this, k) ?: "ما مختار ملف بعد" }

        listBox.removeAllViews()
        if (all.isEmpty()) {
            listBox.addView(card().apply {
                gravity = Gravity.CENTER
                addView(tv("📝", 34f).apply { gravity = Gravity.CENTER })
                addView(tv("القائمة فارغة", 16f, dark, true).apply { gravity = Gravity.CENTER })
                addView(tv("اكتب الأغراض الي تحتاجها فوق", 14f, grey).apply { gravity = Gravity.CENTER })
            })
            return
        }

        val c = card().apply { setPadding(dp(6), dp(4), dp(6), dp(4)) }
        (pending + done).forEachIndexed { idx, item ->
            if (idx > 0) c.addView(divider())
            c.addView(itemRow(item))
        }
        listBox.addView(c)

        if (done.isNotEmpty()) {
            listBox.addView(pill("🧹 امسح الي اشتريتها (${done.size})", grey, Color.parseColor("#E9ECF3")) {
                Items.clearDone(this)
            }.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) } })
        }
    }

    private fun itemRow(item: Item): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            setOnClickListener { Items.toggle(this@MainActivity, item.id) }
        }
        val check = TextView(this).apply {
            text = if (item.done) "✓" else ""
            textSize = 15f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (item.done) setColor(green) else { setColor(Color.WHITE); setStroke(dp(2), Color.parseColor("#C5CBD8")) }
            }
        }
        row.addView(check, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(14) })
        val t = tv(item.text, 17f, if (item.done) grey else dark).apply {
            if (item.done) paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        }
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(tv("✕", 16f, Color.parseColor("#B4BAC8")).apply {
            setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener { Items.remove(this@MainActivity, item.id) }
        })
        return row
    }
}
