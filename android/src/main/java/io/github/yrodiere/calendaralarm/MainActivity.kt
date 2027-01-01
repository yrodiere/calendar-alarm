package io.github.yrodiere.calendaralarm

import android.Manifest.permission.READ_CALENDAR
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import android.content.DialogInterface
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Bundle
import java.time.Duration
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.tabs.TabLayout
import android.provider.CalendarContract.Calendars
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    private enum class Page(val title: String) { SETTINGS("Settings"), CALENDARS("Calendars"), UPCOMING("Upcoming") }
    private var page = Page.SETTINGS
    private lateinit var form: LinearLayout
    private val settings by lazy {
        getSharedPreferences("settings", 0).also {
            if (it.contains("response.accepted") || it.contains("duration.timed") || it.contains("response.unknown"))
                it.edit().remove("response.accepted").remove("duration.timed").remove("response.unknown").apply()
        }
    }
    private val status by lazy { getSharedPreferences("status", 0) }
    private var upcomingList: LinearLayout? = null
    private var receipts: SharedPreferences? = null
    private var syncStatus: TextView? = null
    private lateinit var syncButton: MaterialButton
    private lateinit var testResult: TextView
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> showStatus() }

    private lateinit var versionWarning: LinearLayout
    private lateinit var versionMessage: TextView
    private val companionVersion by lazy { packageManager.getPackageInfo(packageName, 0).versionName.orEmpty() }
    private lateinit var batteryStatus: TextView
    private lateinit var exemptionButton: MaterialButton
    private var promptedThisVisit = false
    private var requestingExemption = false
    private var renderedWithCalendarAccess = false
    private val exemptionRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        requestingExemption = false
        updateBatteryStatus()
    }

    private fun isExempt() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun requestExemption() {
        if (isExempt() || requestingExemption) return
        requestingExemption = true
        try {
            exemptionRequest.launch(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", packageName, null)))
        } catch (_: ActivityNotFoundException) {
            requestingExemption = false
            Toast.makeText(this, R.string.battery_request_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun updateBatteryStatus() {
        if (page != Page.SETTINGS) return
        val exempt = isExempt()
        batteryStatus.setText(if (exempt) R.string.battery_exempt else R.string.battery_not_exempt)
        exemptionButton.visibility = if (exempt) View.GONE else View.VISIBLE
    }

    override fun onResume() {
        super.onResume()
        if (renderedWithCalendarAccess != hasCalendarAccess()) {
            render()
            SyncJob.enable(this)
        }
        updateBatteryStatus()
        if (!promptedThisVisit) {
            promptedThisVisit = true
            requestExemption()
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!requestingExemption && !hasCalendarAccess() && !settings.getBoolean("askedForCalendar", false)) {
            settings.edit().putBoolean("askedForCalendar", true).apply()
            requestPermissions(arrayOf(READ_CALENDAR), 1)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        promptedThisVisit = state?.getBoolean("promptedThisVisit") == true
        requestingExemption = state?.getBoolean("requestingExemption") == true
        val scroll = ScrollView(this)
        form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(24))
        }
        page = Page.entries.firstOrNull { it.name == state?.getString("page") } ?: Page.SETTINGS
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = MaterialToolbar(this).apply { setTitle(R.string.app_name) }
        root.addView(toolbar)
        setSupportActionBar(toolbar)
        val actions = LinearLayout(this).apply {
            setPaddingRelative(dp(20), 0, dp(20), 0)
            root.addView(this)
        }
        actions.addView(button("Test reminder", MaterialR.attr.materialButtonStyle) {
            TestReminder.start(applicationContext)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        syncButton = button("Sync now", MaterialR.attr.materialButtonOutlinedStyle) {
            SyncJob.request(this, resend = true)
        }
        actions.addView(syncButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        testResult = label(root, "", MaterialR.style.TextAppearance_Material3_BodyMedium).apply {
            setPaddingRelative(dp(20), 0, dp(20), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val tabs = TabLayout(this)
        for (destination in Page.entries) tabs.addTab(tabs.newTab().setText(destination.title), destination == page)
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                page = Page.entries[tab.position]
                render()
                scroll.scrollTo(0, 0)
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        root.addView(tabs)
        root.addView(scroll)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val padding = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }
        scroll.addView(form)
        setContentView(root)
        val light = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (light) bars else 0, bars)
        render()
        SyncJob.enable(this)
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putBoolean("promptedThisVisit", promptedThisVisit)
        state.putBoolean("requestingExemption", requestingExemption)
        state.putString("page", page.name)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun showStatus() {
        val result = status.getString("testResult", "").orEmpty()
        testResult.text = result
        testResult.visibility = if (result.isEmpty()) View.GONE else View.VISIBLE
        syncStatus?.let { label ->
            val watchStatus = status.getString("message", "Reading calendar…")
            val deadline = status.getLong("phoneDeadline", 0)
            label.text = if (deadline > java.time.Instant.now().epochSecond) {
                val time = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,
                    java.text.DateFormat.SHORT).format(java.util.Date(deadline * 1000))
                "Next phone alarm $time\n$watchStatus"
            } else watchStatus
        }
        if (page == Page.UPCOMING) showUpcoming()
        if (page != Page.SETTINGS) return
        val installed = status.getString("watchRelease", null)
        versionWarning.visibility = if (installed != null && installed != companionVersion) View.VISIBLE else View.GONE
        versionMessage.text = if (installed.isNullOrEmpty())
            "The watchapp does not report its version. Install the PBW for companion $companionVersion."
        else "Watchapp $installed differs from companion $companionVersion. Install the matching PBW."
    }

    private fun showUpcoming() {
        val list = upcomingList ?: return
        val watch = status.getString("currentWatch", null)
        val current = watch?.let { getSharedPreferences("watch.$it", 0) }
        if (receipts !== current) {
            receipts?.unregisterOnSharedPreferenceChangeListener(listener)
            receipts = current
            current?.registerOnSharedPreferenceChangeListener(listener)
        }
        renderUpcoming(list, org.json.JSONArray(status.getString("upcoming", "[]")), current,
            java.time.Instant.now().epochSecond)
    }

    internal fun renderUpcoming(list: LinearLayout, rows: org.json.JSONArray, current: SharedPreferences?, now: Long) {
        list.removeAllViews()
        val format = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        var count = 0
        var children = list
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val deadline = row.getLong("due")
            if (deadline <= now) continue
            count++
            if (count > SyncJob.OFFLINE_LIMIT + 10) continue
            if (count == 1 || count == SyncJob.OFFLINE_LIMIT + 1) {
                val title = if (count == 1) "Next for watch" else "Later reminders"
                heading(title, list)
                children = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPaddingRelative(dp(24), 0, 0, 0)
                    list.addView(this)
                }
            }
            val key = "${row.getLong("id")}:$deadline"
            val source = row.remove("sourceCalendar") as? String
            val delivery = WatchInventory.delivery(current, key, row.toString(), format)
            reminderTitle(children, row.getString("title"), source)
            val body = MaterialR.style.TextAppearance_Material3_BodyMedium
            label(children, format.format(java.util.Date(deadline * 1000)), body)
            label(children, "Offline copy · $delivery", body).apply {
                gravity = Gravity.END
                setTypeface(typeface, android.graphics.Typeface.ITALIC)
            }
        }
        val remaining = count - SyncJob.OFFLINE_LIMIT - 10
        if (remaining > 0) {
            val footer = resources.getQuantityString(R.plurals.more_reminders, remaining, remaining)
            label(children, footer, MaterialR.style.TextAppearance_Material3_BodyMedium)
        }
        if (count == 0) label(list, "No upcoming reminders", MaterialR.style.TextAppearance_Material3_BodyMedium)
    }

    private fun reminderTitle(parent: LinearLayout, title: String, calendar: String?) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
            parent.addView(this)
        }
        val body = MaterialR.style.TextAppearance_Material3_BodyMedium
        label(line, title, MaterialR.style.TextAppearance_Material3_TitleMedium)
            .layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        if (!calendar.isNullOrBlank()) {
            label(line, calendar, body).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                gravity = Gravity.END
                setPaddingRelative(dp(8), 0, 0, 0)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // A close notification may have been missed while the companion was stopped.
        if (status.contains("verifiedWatch")) {
            status.edit().remove("verifiedWatch").apply()
            if (hasCalendarAccess()) SyncJob.request(this)
        }
        status.edit().remove("watchRelease").apply()
        SyncJob.checkVersion(this)
        status.registerOnSharedPreferenceChangeListener(listener)
        showStatus()
    }

    override fun onStop() {
        if (!requestingExemption && !isChangingConfigurations) promptedThisVisit = false
        receipts?.unregisterOnSharedPreferenceChangeListener(listener)
        receipts = null
        status.unregisterOnSharedPreferenceChangeListener(listener)
        super.onStop()
    }

    private fun button(title: String, style: Int, action: () -> Unit) =
        MaterialButton(this, null, style).apply {
            text = title
            setOnClickListener { action() }
        }

    private fun label(parent: LinearLayout, title: String, appearance: Int) =
        MaterialTextView(this).apply {
            setTextAppearance(appearance)
            text = title
            parent.addView(this)
        }

    private fun heading(text: String, parent: LinearLayout = form) {
        label(parent, text, MaterialR.style.TextAppearance_Material3_TitleMedium)
            .setPadding(0, dp(18), 0, dp(4))
    }

    private fun supportingText(parent: LinearLayout, resource: Int) {
        val text = label(parent, getString(resource), MaterialR.style.TextAppearance_Material3_BodyMedium)
        text.setTextColor(MaterialColors.getColor(text, MaterialR.attr.colorOnSurfaceVariant))
    }

    private fun check(group: String, value: String, title: String) {
        val key = "$group.$value"
        val choice = MaterialCheckBox(this)
        choice.text = title
        choice.isChecked = settings.getBoolean(key, value != "declined")
        choice.setOnCheckedChangeListener { _, enabled ->
            settings.edit().putBoolean(key, enabled).apply()
            SyncJob.request(this)
        }
        form.addView(choice)
    }

    private fun group(title: String, key: String, description: Int, values: List<FilterChoice>) {
        heading(title)
        supportingText(form, description)
        for (choice in values.filterNot { it.alwaysIncluded }) {
            val value = choice.key
            val name = value.replaceFirstChar { it.uppercaseChar() }
            check(key, value, name)
        }
    }

    private fun duration(total: Int): String {
        val time = Duration.ofSeconds(total.toLong())
        val parts = buildList {
            if (time.toHours() > 0) add(Measure(time.toHours(), MeasureUnit.HOUR))
            if (time.toMinutesPart() > 0) add(Measure(time.toMinutesPart(), MeasureUnit.MINUTE))
            if (time.toSecondsPart() > 0 || isEmpty()) add(Measure(time.toSecondsPart(), MeasureUnit.SECOND))
        }
        val formatter = MeasureFormat.getInstance(resources.configuration.locales[0], MeasureFormat.FormatWidth.WIDE)
        return formatter.formatMeasures(*parts.toTypedArray())
    }

    private fun wheel(row: LinearLayout, name: String, maximum: Int, initial: Int): NumberPicker {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        row.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(MaterialTextView(this).apply { text = name })
        return NumberPicker(this).apply {
            contentDescription = name
            maxValue = maximum
            wrapSelectorWheel = false
            value = initial
            column.addView(this)
        }
    }

    private fun timing(title: String, interval: AlarmInterval, description: Int) {
        val minimum = interval.minimum.seconds.toInt()
        val maximum = interval.maximum.seconds.toInt()
        val setting = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            val ripple = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            setBackgroundResource(ripple.resourceId)
            isFocusable = true
        }
        fun summary(seconds: Int) = "$title  ·  ${duration(seconds)}"
        val headline = label(setting, summary(interval.secondsIn(settings)), MaterialR.style.TextAppearance_Material3_BodyLarge)
        supportingText(setting, description)
        form.addView(setting)
        setting.setOnClickListener {
            val value = Duration.ofSeconds(interval.secondsIn(settings).toLong())
            val row = LinearLayout(this).apply { setPadding(dp(12), dp(16), dp(12), 0) }
            val hours = wheel(row, "Hours", Duration.ofSeconds(maximum.toLong()).toHours().toInt(), value.toHours().toInt())
            val minutes = wheel(row, "Minutes", 59, value.toMinutesPart())
            val seconds = wheel(row, "Seconds", 59, value.toSecondsPart())
            val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(row)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).show()
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                row.clearFocus()
                val total = Duration.ofHours(hours.value.toLong()).plusMinutes(minutes.value.toLong())
                    .plusSeconds(seconds.value.toLong()).seconds.toInt()
                if (total in minimum..maximum) {
                    settings.edit().putInt(interval.key, total).apply()
                    headline.text = summary(total)
                    SyncJob.request(this)
                    dialog.dismiss()
                } else {
                    Toast.makeText(this, "Choose ${duration(minimum)} to ${duration(maximum)}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun render() {
        renderedWithCalendarAccess = hasCalendarAccess()
        syncButton.isEnabled = renderedWithCalendarAccess
        upcomingList = null
        receipts?.unregisterOnSharedPreferenceChangeListener(listener)
        receipts = null
        syncStatus = null
        form.removeAllViews()
        when (page) {
            Page.UPCOMING -> {
                if (hasCalendarAccess()) {
                    syncStatus = label(form, "", MaterialR.style.TextAppearance_Material3_BodyMedium)
                    showStatus()
                    upcomingList = LinearLayout(this).also {
                        it.orientation = LinearLayout.VERTICAL
                        form.addView(it)
                    }
                    showUpcoming()
                } else permissionButton()
                return
            }
            Page.CALENDARS -> {
                if (hasCalendarAccess()) calendars() else permissionButton()
                return
            }
            Page.SETTINGS -> Unit
        }
        versionWarning = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        form.addView(versionWarning)
        versionMessage = label(versionWarning, "", MaterialR.style.TextAppearance_Material3_BodyLarge)
        versionWarning.addView(button("Open GitHub release", MaterialR.attr.materialButtonOutlinedStyle) {
            val releases = "https://github.com/yrodiere/calendar-alarm/releases"
            val url = if (companionVersion == "0.0.0") releases else "$releases/tag/v$companionVersion"
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "Open $url in a browser", Toast.LENGTH_LONG).show()
            }
        })
        showStatus()
        heading(getString(R.string.battery_heading))
        batteryStatus = label(form, "", MaterialR.style.TextAppearance_Material3_BodyLarge)
        supportingText(form, R.string.battery_summary)
        exemptionButton = button(getString(R.string.battery_request), MaterialR.attr.materialButtonOutlinedStyle) { requestExemption() }
        form.addView(exemptionButton)
        updateBatteryStatus()
        if (!hasCalendarAccess()) {
            permissionButton()
            return
        }
        heading("Alarm timing")
        timing("Snooze", AlarmInterval.SNOOZE, R.string.snooze_summary)
        timing("Auto-snooze timeout", AlarmInterval.AUTO_SNOOZE_TIMEOUT, R.string.timeout_summary)
        timing("Catch-up window", AlarmInterval.CATCHUP, R.string.catchup_summary)
        timing("Backlight", AlarmInterval.BACKLIGHT, R.string.backlight_summary)
        val patterns = VibrationPattern.entries
        val patternButton = button("Vibration · ${VibrationPattern.selected(settings).label}", MaterialR.attr.materialButtonOutlinedStyle) {
            MaterialAlertDialogBuilder(this).setTitle("Vibration pattern")
                .setSingleChoiceItems(patterns.map { it.label }.toTypedArray(), VibrationPattern.selected(settings).ordinal) { dialog, index ->
                    settings.edit().putInt(VibrationPattern.KEY, patterns[index].wireId).apply()
                    SyncJob.request(this)
                    dialog.dismiss()
                    render()
                }.setNegativeButton("Cancel", null).show()
        }
        form.addView(patternButton)
        group("Attendance", "response", R.string.attendance_summary, Attendance.entries)
        group("Event duration", "duration", R.string.duration_summary, EventLength.entries)
        group("Availability", "availability", R.string.availability_summary, Availability.entries)
    }

    private fun hasCalendarAccess() = checkSelfPermission(READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun permissionButton() {
        label(form, "Calendar access lets Calendar Alarm read your reminders. You can enable Calendar under Permissions in the phone’s app settings.",
            MaterialR.style.TextAppearance_Material3_BodyMedium)
        form.addView(button("Allow calendar access", MaterialR.attr.materialButtonOutlinedStyle) {
            if (settings.getBoolean("calendarDenied", false) && !shouldShowRequestPermissionRationale(READ_CALENDAR)) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            } else requestPermissions(arrayOf(READ_CALENDAR), 1)
        })
    }

    private fun calendars() {
        heading("Visible calendars")
        supportingText(form, R.string.calendar_summary)
        val columns = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE)
        val groups = linkedMapOf<Pair<String, String>, MutableList<Pair<String, String>>>()
        contentResolver.query(Calendars.CONTENT_URI, columns, "${Calendars.VISIBLE}=1", null,
            "${Calendars.ACCOUNT_NAME}, ${Calendars.ACCOUNT_TYPE}, ${Calendars.CALENDAR_DISPLAY_NAME}")?.use { c ->
            while (c.moveToNext()) {
                val account = c.text(Calendars.ACCOUNT_NAME) to c.text(Calendars.ACCOUNT_TYPE)
                groups.getOrPut(account) { mutableListOf() }.add(c.text(Calendars._ID) to c.text(Calendars.CALENDAR_DISPLAY_NAME))
            }
        }
        for ((account, calendars) in groups) {
            val parent = MaterialCheckBox(this)
            parent.text = if (groups.keys.count { it.first == account.first } > 1)
                "${account.first} · ${account.second}" else account.first
            form.addView(parent)
            val children = calendars.map { (id, name) ->
                MaterialCheckBox(this).apply {
                    text = name
                    setPaddingRelative(dp(24), paddingTop, paddingEnd, paddingBottom)
                    isChecked = settings.getBoolean("calendar.$id", true)
                    form.addView(this)
                }
            }
            fun updateAccount() {
                parent.checkedState = when (children.count { it.isChecked }) {
                    0 -> MaterialCheckBox.STATE_UNCHECKED
                    children.size -> MaterialCheckBox.STATE_CHECKED
                    else -> MaterialCheckBox.STATE_INDETERMINATE
                }
            }
            updateAccount()
            children.forEachIndexed { index, child ->
                child.setOnClickListener {
                    settings.edit().putBoolean("calendar.${calendars[index].first}", child.isChecked).apply()
                    updateAccount()
                    SyncJob.request(this)
                }
            }
            parent.setOnClickListener {
                val select = children.any { !it.isChecked }
                val edit = settings.edit()
                children.forEachIndexed { index, child ->
                    child.isChecked = select
                    edit.putBoolean("calendar.${calendars[index].first}", select)
                }
                edit.apply()
                updateAccount()
                SyncJob.request(this)
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 1) settings.edit().putBoolean("calendarDenied", !hasCalendarAccess()).apply()
        render()
        SyncJob.enable(this)
    }
}
