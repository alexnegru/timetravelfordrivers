package io.github.alexnegru.timetravel

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import io.github.alexnegru.timetravel.core.Geo
import io.github.alexnegru.timetravel.core.LatLon
import io.github.alexnegru.timetravel.core.Place
import io.github.alexnegru.timetravel.core.RouteTracker
import io.github.alexnegru.timetravel.core.SpeedAverager
import io.github.alexnegru.timetravel.ui.LadderView
import io.github.alexnegru.timetravel.ui.Scheme
import java.util.concurrent.Executors

/**
 * Runs for the length of one trip. It reads the GPS, gets the route, keeps
 * the trip state current and owns the floating window.
 */
class TripService : Service(), LocationListener {

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val averager = SpeedAverager(AVERAGE_WINDOW_MS)
    private var routing = false
    private var lastRouteAt = 0L
    private var offRouteFixes = 0
    private var listening = false
    private var overlay: LadderView? = null
    private var currentDest: Place? = null
    private val onTripChanged = { syncWithTrip() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Store.init(this)
        if (intent?.action == ACTION_END) {
            Trip.finish()
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        if (Trip.destination == null) {
            // The system started the service again with no trip in memory.
            stopSelf()
            return START_NOT_STICKY
        }
        if (Trip.destination !== currentDest) {
            // A new destination replaced the old one while the service ran.
            currentDest = Trip.destination
            averager.clear()
            lastRouteAt = 0L
            offRouteFixes = 0
        }
        Trip.addListener(onTripChanged)
        startLocation()
        syncWithTrip()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Trip.removeListener(onTripChanged)
        if (listening) locationManager().removeUpdates(this)
        listening = false
        hideOverlay()
        io.shutdownNow()
        super.onDestroy()
    }

    private fun syncWithTrip() {
        if (Trip.destination == null) {
            stopSelf()
            return
        }
        if (Trip.overlayWanted) showOverlay() else hideOverlay()
        overlay?.rows = Trip.ladder()
    }

    // ---- Location ----

    private fun locationManager() = getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private fun startLocation() {
        if (listening) return
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Trip.status = "Location permission is missing"
            Trip.changed()
            return
        }
        val lm = locationManager()
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            Trip.status = "Turn on location (GPS)"
            Trip.changed()
        }
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
            listening = true
            // A recent fix lets the route request start before the first new fix.
            lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let {
                val ageMs = (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1_000_000
                if (ageMs < 60_000 && Trip.tracker == null) requestRoute(LatLon(it.latitude, it.longitude))
            }
        } catch (e: SecurityException) {
            Trip.status = "Location permission is missing"
            Trip.changed()
        } catch (e: IllegalArgumentException) {
            Trip.status = "This device has no GPS"
            Trip.changed()
        }
    }

    override fun onLocationChanged(loc: Location) {
        val dest = Trip.destination ?: return
        val now = SystemClock.elapsedRealtime()
        val here = LatLon(loc.latitude, loc.longitude)
        val kmh = if (loc.hasSpeed()) loc.speed * 3.6 else null
        if (kmh != null) averager.add(now, kmh)
        Trip.here = here
        Trip.speedKmh = kmh
        Trip.avgKmh = averager.average(now)
        val accuracy = if (loc.hasAccuracy()) loc.accuracy else 999f
        Trip.stats.add(now, here, accuracy)

        val tracker = Trip.tracker
        if (tracker == null) {
            requestRoute(here)
        } else {
            val p = tracker.update(here)
            Trip.remainingM = p.remainingM
            if (p.offRouteM > OFF_ROUTE_M && accuracy < 50f) offRouteFixes++ else offRouteFixes = 0
            if (offRouteFixes >= OFF_ROUTE_FIXES) requestRoute(here)
            val nearEnd = p.remainingM < ARRIVE_M || Geo.distance(here, dest.point) < ARRIVE_M
            if (nearEnd && accuracy < 50f) {
                Trip.finish()   // The listener stops the service.
                return
            }
        }
        Trip.changed()
    }

    @Deprecated("Needed on Android 9 and older, where the interface has no default")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) {
        if (Trip.status == "Turn on location (GPS)") {
            Trip.status = if (Trip.tracker == null) "Waiting for GPS" else null
            Trip.changed()
        }
    }

    override fun onProviderDisabled(provider: String) {
        Trip.status = "Turn on location (GPS)"
        Trip.changed()
    }

    private fun requestRoute(from: LatLon) {
        val dest = Trip.destination ?: return
        val now = SystemClock.elapsedRealtime()
        if (routing || (lastRouteAt != 0L && now - lastRouteAt < ROUTE_MIN_INTERVAL_MS)) return
        routing = true
        lastRouteAt = now
        if (Trip.tracker == null) {
            Trip.status = "Calculating the route"
            Trip.changed()
        }
        val api = Api(this)
        io.execute {
            val result = runCatching {
                val r = api.route(from, dest.point)
                RouteTracker(Geo.decodePolyline(r.polyline))
            }
            main.post {
                routing = false
                if (Trip.destination !== dest) return@post
                result.onSuccess {
                    offRouteFixes = 0
                    Trip.setRoute(it)
                }.onFailure {
                    // An old route stays in use when a new one cannot be had.
                    if (Trip.tracker == null) {
                        Trip.status = "No route: ${it.message ?: "network error"}"
                        Trip.changed()
                    }
                }
            }
        }
    }

    // ---- Notification ----

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Trip in progress", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val end = PendingIntent.getService(
            this, 1, Intent(this, TripService::class.java).setAction(ACTION_END), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Trip in progress")
            .setContentText(Trip.destination?.name ?: "")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "End trip", end).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    // ---- Floating window ----

    private fun showOverlay() {
        if (overlay != null || !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = resources.displayMetrics.density
        val prefs = getSharedPreferences("overlay", Context.MODE_PRIVATE)
        val lp = WindowManager.LayoutParams(
            (230 * d).toInt(), (150 * d).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", (16 * d).toInt())
            y = prefs.getInt("y", (120 * d).toInt())
        }
        val view = LadderView(this).apply {
            background = GradientDrawable().apply {
                setColor(0xF0141C26.toInt())
                cornerRadius = 14 * d
                setStroke((1 * d).toInt().coerceAtLeast(1), Scheme.DARK.track)
            }
            val p = (6 * d).toInt()
            setPadding(p, p, p, p)
            // The window sits on a map, so it is dark in both modes.
            scheme = Scheme.DARK
            rows = Trip.ladder()
        }
        // Drag to move. Double tap to open the app.
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                startActivity(
                    Intent(this@TripService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return true
            }
        })
        view.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0; var startY = 0; var downX = 0f; var downY = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                taps.onTouchEvent(e)
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x; startY = lp.y; downX = e.rawX; downY = e.rawY
                    }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = startX + (e.rawX - downX).toInt()
                        lp.y = startY + (e.rawY - downY).toInt()
                        if (v.isAttachedToWindow) wm.updateViewLayout(v, lp)
                    }
                    MotionEvent.ACTION_UP ->
                        prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                }
                return true
            }
        })
        try {
            wm.addView(view, lp)
            overlay = view
        } catch (e: RuntimeException) {
            // The permission can go away between the check and the call.
            Trip.overlayWanted = false
        }
    }

    private fun hideOverlay() {
        val view = overlay ?: return
        overlay = null
        runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(view) }
    }

    companion object {
        const val ACTION_END = "io.github.alexnegru.timetravel.END"
        private const val CHANNEL = "trip"
        private const val NOTIFICATION_ID = 1
        private const val AVERAGE_WINDOW_MS = 40_000L
        private const val OFF_ROUTE_M = 120.0
        private const val OFF_ROUTE_FIXES = 5
        private const val ROUTE_MIN_INTERVAL_MS = 20_000L
        private const val ARRIVE_M = 40.0
    }
}
