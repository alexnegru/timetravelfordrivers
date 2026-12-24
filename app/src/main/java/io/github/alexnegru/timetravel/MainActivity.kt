package io.github.alexnegru.timetravel

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import io.github.alexnegru.timetravel.core.DestinationParser
import io.github.alexnegru.timetravel.core.Eta
import io.github.alexnegru.timetravel.core.LatLon
import io.github.alexnegru.timetravel.core.Place
import io.github.alexnegru.timetravel.core.TripStats
import io.github.alexnegru.timetravel.ui.DialView
import io.github.alexnegru.timetravel.ui.Fonts
import io.github.alexnegru.timetravel.ui.LadderView
import io.github.alexnegru.timetravel.ui.Palette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * One activity with three panes: destination search, the trip display and
 * the trip summary. The trip state decides which pane shows.
 */
class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val onTripChanged = { render() }
    private var pendingPlace: Place? = null
    private var searchSerial = 0

    private lateinit var searchPane: LinearLayout
    private lateinit var input: EditText
    private lateinit var searchStatus: TextView
    private lateinit var lists: LinearLayout
    /** The places of the last search. Null when no search is on the screen. */
    private var found: List<Place>? = null
    private val c get() = Palette.s

    private lateinit var tripPane: LinearLayout
    private lateinit var tripHeader: TextView
    private lateinit var tripStatus: TextView
    private lateinit var dial: DialView
    private lateinit var ladder: LadderView

    private lateinit var summaryPane: LinearLayout
    private lateinit var summaryTitle: TextView
    private lateinit var summaryValues: List<TextView>
    private lateinit var summaryLadder: LadderView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Palette.follow(resources.configuration)
        val root = FrameLayout(this).apply { setBackgroundColor(c.bg) }
        buildSearchPane()
        buildTripPane()
        buildSummaryPane()
        root.addView(searchPane, MATCH_PARENT, MATCH_PARENT)
        root.addView(tripPane, MATCH_PARENT, MATCH_PARENT)
        root.addView(summaryPane, MATCH_PARENT, MATCH_PARENT)
        // Android 15 draws the app under the system bars. Keep the content clear of them.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()
                )
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom
                )
            }
            insets
        }
        setContentView(root)
        applyOrientation()
        render()
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // The app is on the screen, so the floating window has no use.
        Trip.overlayWanted = false
        Trip.addListener(onTripChanged)
        render()
    }

    override fun onStop() {
        Trip.removeListener(onTripChanged)
        super.onStop()
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation()
    }

    /** Dial beside the lines in a wide window, dial above the lines in a tall one. */
    private fun applyOrientation() {
        val c = resources.configuration
        tripBody.orientation =
            if (c.screenWidthDp > c.screenHeightDp) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        // A short window (split screen) has no room for the dial above the lines.
        val tall = c.screenHeightDp >= 420 || c.screenWidthDp > c.screenHeightDp
        dial.visibility = if (tall) View.VISIBLE else View.GONE
    }

    // ---- Panes ----

    private lateinit var tripBody: LinearLayout

    private fun buildSearchPane() {
        searchPane = column().apply { setPadding(dp(16), dp(20), dp(16), dp(8)) }
        searchPane.addView(label("Time Travel", 26f, c.text, bold = true))
        searchPane.addView(label("for Drivers", 14f, c.dim).apply { setPadding(0, 0, 0, dp(16)) })

        input = EditText(this).apply {
            hint = "Where to?"
            setHintTextColor(c.faint)
            setTextColor(c.text)
            typeface = Fonts.medium(this@MainActivity)
            background = null
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(dp(20), dp(14), dp(8), dp(14))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false
            }
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = round(c.card, 28)
            elevation = dp(2).toFloat()
            setPadding(0, 0, dp(6), 0)
        }
        bar.addView(input, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(button("Search", primary = true, small = true) { search() }, WRAP_CONTENT, WRAP_CONTENT)
        searchPane.addView(bar, MATCH_PARENT, WRAP_CONTENT)

        searchStatus = label("", 14f, c.dim).apply { setPadding(dp(4), dp(12), dp(4), dp(4)) }
        searchPane.addView(searchStatus)

        lists = column().apply { setPadding(dp(2), dp(4), dp(2), dp(8)) }
        searchPane.addView(
            ScrollView(this).apply { clipToPadding = false; addView(lists) },
            LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        )

        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        footer.addView(label("v${BuildConfig.VERSION_NAME}", 12f, c.faint), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        footer.addView(label("Settings", 14f, c.accent, bold = true).apply {
            setPadding(dp(12), dp(8), dp(4), dp(8))
            setOnClickListener { showSettings() }
        })
        searchPane.addView(footer, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun buildTripPane() {
        tripPane = column().apply { setPadding(dp(12), dp(12), dp(12), dp(8)) }
        tripHeader = label("", 17f, c.text, bold = true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        tripStatus = label("", 14f, c.accent)
        val head = column().apply {
            background = round(c.card, 20)
            elevation = dp(2).toFloat()
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        head.addView(tripHeader, MATCH_PARENT, WRAP_CONTENT)
        head.addView(tripStatus, MATCH_PARENT, WRAP_CONTENT)
        tripPane.addView(head, MATCH_PARENT, WRAP_CONTENT)

        dial = DialView(this)
        ladder = LadderView(this)
        tripBody = LinearLayout(this)
        tripBody.addView(dial, LinearLayout.LayoutParams(0, 0, 1f).matchCross())
        tripBody.addView(ladder, LinearLayout.LayoutParams(0, 0, 1f).matchCross())
        tripPane.addView(tripBody, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })

        tripPane.addView(
            button("Open in Waze", primary = true) { openWaze() },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(4), dp(8), dp(4), 0) }
        )
        val buttons = LinearLayout(this)
        val lp = { LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { setMargins(dp(4), dp(8), dp(4), 0) } }
        buttons.addView(button("Float") { float() }, lp())
        buttons.addView(button("End trip") { endTrip() }, lp())
        tripPane.addView(buttons, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun buildSummaryPane() {
        summaryPane = column().apply { setPadding(dp(16), dp(20), dp(16), dp(8)) }
        summaryPane.addView(label("Trip summary", 26f, c.text, bold = true))
        summaryTitle = label("", 16f, c.dim).apply { setPadding(0, dp(2), 0, dp(14)) }
        summaryPane.addView(summaryTitle)

        val tiles = LinearLayout(this)
        summaryValues = listOf("Time", "Distance", "Average").mapIndexed { i, name ->
            val value = label("", 20f, c.text, bold = true).apply { setSingleLine() }
            val tile = column().apply {
                background = round(c.card, 18)
                elevation = dp(2).toFloat()
                setPadding(dp(12), dp(12), dp(12), dp(12))
                addView(value)
                addView(label(name, 12f, c.dim))
            }
            tiles.addView(tile, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                setMargins(if (i == 0) dp(2) else dp(5), dp(2), if (i == 2) dp(2) else dp(5), dp(4))
            })
            value
        }
        summaryPane.addView(tiles, MATCH_PARENT, WRAP_CONTENT)
        summaryPane.addView(
            label("The same distance at a different average speed:", 14f, c.dim)
                .apply { setPadding(dp(2), dp(16), 0, dp(4)) }
        )
        summaryLadder = LadderView(this).apply { baseLabel = "YOU" }
        summaryPane.addView(summaryLadder, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        summaryPane.addView(button("Done", primary = true) { Trip.dismissSummary() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    /**
     * The body changes between vertical and horizontal. With MATCH_PARENT on
     * both axes and equal weights, the two views share the space in both cases.
     */
    private fun LinearLayout.LayoutParams.matchCross() = apply {
        width = MATCH_PARENT
        height = MATCH_PARENT
    }

    // ---- Render ----

    private fun render() {
        val dest = Trip.destination
        val summary = Trip.summary
        val home = dest == null && summary == null
        searchPane.visibility = if (home) View.VISIBLE else View.GONE
        tripPane.visibility = if (dest != null) View.VISIBLE else View.GONE
        summaryPane.visibility = if (dest == null && summary != null) View.VISIBLE else View.GONE

        if (dest != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val km = Trip.remainingM?.let { " · " + formatKm(it) } ?: ""
            tripHeader.text = dest.name + km
            tripStatus.text = Trip.status ?: ""
            tripStatus.visibility = if (Trip.status == null) View.GONE else View.VISIBLE
            dial.speedKmh = Trip.speedKmh
            ladder.rows = Trip.ladder()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (summary != null) renderSummary(summary)
        if (home) renderLists()
    }

    private fun renderSummary(s: TripStats.Summary) {
        summaryTitle.text = s.destination
        summaryValues[0].text = Eta.formatDuration(s.seconds)
        summaryValues[1].text = formatKm(s.distanceM)
        summaryValues[2].text = String.format(Locale.US, "%.0f km/h", s.avgKmh)
        summaryLadder.rows = s.rows
    }

    /** Search results when there are some. If not, the recent destinations and the trip history. */
    private fun renderLists() {
        lists.removeAllViews()
        val found = found
        if (found != null) {
            for (p in found) lists.addView(row(p.name, p.address, onClick = { startTrip(p) }))
            lists.addView(label("Clear results", 14f, c.accent, bold = true).apply {
                setPadding(dp(8), dp(10), dp(8), dp(10))
                setOnClickListener { clearResults() }
            })
            return
        }
        val recents = Store.recents()
        if (recents.isNotEmpty()) {
            lists.addView(section("Recent"))
            for (p in recents) {
                lists.addView(row(p.name, p.address, onClick = { startTrip(p) }, onDelete = {
                    Store.removeRecent(p)
                    renderLists()
                }))
            }
        }
        val trips = Store.trips()
        if (trips.isNotEmpty()) {
            lists.addView(section("Trip history"))
            val date = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault())
            for (t in trips) {
                val s = t.summary
                val facts = String.format(
                    Locale.US, "%s · %s · %s · %.0f km/h",
                    date.format(Date(t.endedAt)), formatKm(s.distanceM), Eta.formatDuration(s.seconds), s.avgKmh
                )
                lists.addView(row(s.destination, facts, onClick = { Trip.showSummary(s) }, onDelete = {
                    AlertDialog.Builder(this)
                        .setMessage("Delete this trip from the history?")
                        .setPositiveButton("Delete") { _, _ ->
                            Store.removeTrip(t.endedAt)
                            renderLists()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }))
            }
        }
    }

    private fun clearResults() {
        searchSerial++
        found = null
        searchStatus.text = ""
        renderLists()
    }

    private fun formatKm(m: Double): String =
        if (m < 1000) "${m.toInt()} m" else String.format(Locale.US, if (m < 100_000) "%.1f km" else "%.0f km", m / 1000)

    // ---- Destination ----

    private fun search() {
        val q = input.text.toString().trim()
        if (q.length < 2) return
        hideKeyboard()
        // Coordinates typed by hand need no server.
        DestinationParser.parse(q).point?.let {
            startTrip(Place(q, "", it.lat, it.lon))
            return
        }
        val serial = ++searchSerial
        searchStatus.text = "Searching…"
        found = null
        renderLists()
        val api = Api(this)
        val near = lastKnownPoint()
        io.execute {
            val r = runCatching { api.search(q, near) }
            main.post {
                if (serial != searchSerial) return@post
                r.onSuccess { showResults(it) }
                    .onFailure { searchStatus.text = it.message ?: "Network error" }
            }
        }
    }

    private fun showResults(places: List<Place>) {
        searchStatus.text = if (places.isEmpty()) "No place found" else ""
        found = places.takeIf { it.isNotEmpty() }
        renderLists()
    }

    /** A place shared from a map app, or a geo: link. */
    private fun handleIntent(intent: Intent?) {
        val text = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        val parsed = DestinationParser.parse(text)
        val point = parsed.point
        if (point != null) {
            startTrip(Place(parsed.label ?: "Shared place", "", point.lat, point.lon))
            return
        }
        // No coordinates in the text: the server reads the link.
        if (Trip.destination != null) Trip.finish()
        Trip.dismissSummary()
        searchStatus.text = "Reading the shared place…"
        val serial = ++searchSerial
        val api = Api(this)
        io.execute {
            val r = runCatching { api.resolve(text) }
            main.post {
                if (serial != searchSerial) return@post
                r.onSuccess { startTrip(it) }.onFailure {
                    input.setText(parsed.label ?: "")
                    searchStatus.text = "Could not read the shared place. Search for it here."
                }
            }
        }
    }

    private fun startTrip(place: Place) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            pendingPlace = place
            val wanted = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION
            )
            if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
            requestPermissions(wanted.toTypedArray(), REQUEST_LOCATION)
            return
        }
        searchSerial++
        searchStatus.text = ""
        found = null
        input.setText("")
        Store.addRecent(place)
        Trip.start(place)
        startForegroundService(Intent(this, TripService::class.java))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_LOCATION) return
        val place = pendingPlace
        pendingPlace = null
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            if (place != null) startTrip(place)
        } else {
            searchStatus.text = "The app needs precise location to measure speed and distance."
        }
    }

    private fun lastKnownPoint(): LatLon? {
        Trip.here?.let { return it }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return runCatching {
            (lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER))
                ?.let { LatLon(it.latitude, it.longitude) }
        }.getOrNull()
    }

    // ---- Trip actions ----

    private fun endTrip() {
        Trip.finish()
    }

    private fun openWaze() {
        val dest = Trip.destination ?: return
        if (!Settings.canDrawOverlays(this) && !isInMultiWindowMode) {
            AlertDialog.Builder(this)
                .setMessage("To show the five lines on top of Waze, allow this app to display over other apps.")
                .setPositiveButton("Allow") { _, _ -> askOverlayPermission() }
                .setNegativeButton("Open Waze without") { _, _ -> launchWaze(dest) }
                .show()
            return
        }
        launchWaze(dest)
    }

    private fun launchWaze(dest: Place) {
        val uri = Uri.parse(String.format(Locale.US, "https://waze.com/ul?ll=%.6f,%.6f&navigate=yes", dest.lat, dest.lon))
        // In split screen this app stays on the screen, so no floating window.
        if (!isInMultiWindowMode && Settings.canDrawOverlays(this)) Trip.overlayWanted = true
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.waze"))
        } catch (e: ActivityNotFoundException) {
            Trip.overlayWanted = false
            try {
                // The link opens the Waze page in the browser or the store.
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (e2: ActivityNotFoundException) {
                Toast.makeText(this, "Waze is not installed", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun float() {
        if (!Settings.canDrawOverlays(this)) {
            askOverlayPermission()
            return
        }
        Trip.overlayWanted = true
        moveTaskToBack(true)
    }

    private fun askOverlayPermission() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Allow \"Display over other apps\" in the system settings", Toast.LENGTH_LONG).show()
        }
    }

    private fun showSettings() {
        val field = EditText(this).apply {
            setText(Api.serverUrl(this@MainActivity))
            hint = "https://…"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(field)
        }
        AlertDialog.Builder(this)
            .setTitle("Server address")
            .setMessage("The server finds places and routes. Leave empty to use the default.")
            .setView(box)
            .setPositiveButton("Save") { _, _ -> Api.setServerUrl(this, field.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---- Small view helpers ----

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun label(text: String, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = if (bold) Fonts.bold(this@MainActivity) else Fonts.regular(this@MainActivity)
    }

    private fun round(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun section(title: String) = label(title, 13f, c.dim, bold = true).apply {
        setPadding(dp(6), dp(14), dp(6), dp(6))
    }

    /** One card of a list: two lines of text, and a delete mark when the item can go. */
    private fun row(title: String, detail: String, onClick: () -> Unit, onDelete: (() -> Unit)? = null): View {
        val card = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = round(c.card, 18)
            elevation = dp(1).toFloat()
            isClickable = true
            setOnClickListener { onClick() }
        }
        val texts = column().apply { setPadding(dp(16), dp(12), dp(8), dp(12)) }
        texts.addView(label(title, 16f, c.text, bold = true).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        })
        if (detail.isNotEmpty()) texts.addView(label(detail, 13f, c.dim).apply { maxLines = 2 })
        card.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (onDelete != null) {
            card.addView(label("✕", 16f, c.faint).apply {
                gravity = Gravity.CENTER
                contentDescription = "Delete"
                setOnClickListener { onDelete() }
            }, LinearLayout.LayoutParams(dp(52), MATCH_PARENT))
        }
        card.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) }
        return card
    }

    private fun button(text: String, primary: Boolean = false, small: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) 14f else 16f)
        setTextColor(if (primary) c.onFill else c.text)
        typeface = Fonts.bold(this@MainActivity)
        gravity = Gravity.CENTER
        setSingleLine()
        // Large target: the driver must not need to aim.
        minimumHeight = dp(if (small) 40 else 54)
        setPadding(dp(18), dp(8), dp(18), dp(8))
        background = round(if (primary) c.fill else c.card, 27)
        if (!primary) elevation = dp(1).toFloat()
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(input.windowToken, 0)
    }

    companion object {
        private const val REQUEST_LOCATION = 1
    }
}
