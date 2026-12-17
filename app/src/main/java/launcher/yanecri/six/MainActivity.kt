package launcher.yanecri.six

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class AppItem(
    val label: String,
    val pkg: String,
    val cn: ComponentName,
    val icon: Drawable,
    val cat: Int
)

class FolderDef(val name: String, val c1: Int, val c2: Int, val cats: Set<Int>?)

@Suppress("DEPRECATION")
class MainActivity : Activity() {

    private val ctx: Activity get() = this
    private val dens: Float get() = resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * dens).toInt()
    private fun dpf(v: Int): Float = v * dens
    private fun col(v: Long): Int = v.toInt()
    private val sw: Int get() = resources.displayMetrics.widthPixels
    private val sh: Int get() = resources.displayMetrics.heightPixels
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val prefs by lazy { getSharedPreferences("y6l", MODE_PRIVATE) }

    private lateinit var root: FrameLayout
    private lateinit var home: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var clock: TextClock
    private lateinit var dateClock: TextClock
    private lateinit var folderBox: LinearLayout
    private lateinit var hint: TextView
    private lateinit var dockBar: LinearLayout
    private lateinit var folderOverlay: FrameLayout
    private lateinit var dim: View
    private lateinit var panel: LinearLayout
    private lateinit var folderTitle: TextView
    private lateinit var folderScroll: ScrollView
    private lateinit var folderGrid: GridLayout
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var grid: GridView
    private lateinit var adapter: DrawerAdapter

    private var apps: List<AppItem> = emptyList()
    private var shown: List<AppItem> = emptyList()
    private var folderOpen = false
    private var drawerOpen = false
    private var stagger = false
    private var openCard: View? = null
    private val cardViews = mutableListOf<View>()

    private val folders = listOf(
        FolderDef("Игры", col(0xFF7C4DFF), col(0xFF448AFF), setOf(0)),
        FolderDef("Медиа", col(0xFFFF416C), col(0xFFFF8E3C), setOf(1, 2, 3)),
        FolderDef("Общение", col(0xFF00C6FF), col(0xFF0072FF), setOf(4, 5)),
        FolderDef("Прочее", col(0xFF11998E), col(0xFF38EF7D), null)
    )

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            reload()
        }
    }

    private val gestures by lazy {
        GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dy = e2.y - e1.y
                if (abs(dy) < dp(90) || abs(vy) < abs(vx)) return false
                if (dy < 0 && vy < -900 && !drawerOpen && !folderOpen) {
                    openDrawer()
                } else if (dy > 0 && vy > 1500 && drawerOpen && gridAtTop()) {
                    closeDrawer()
                } else if (dy > 0 && vy > 1500 && folderOpen && folderScroll.scrollY == 0) {
                    closeFolder()
                }
                return false
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false

        buildUi()
        loadApps()
        refreshFolders()
        refreshDock()
        adapter.notifyDataSetChanged()
        setContentView(root)
        intro()

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pkgReceiver, f, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(pkgReceiver, f)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(pkgReceiver)
        } catch (e: Exception) {
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        closeAll()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onBackPressed() {
        if (folderOpen) closeFolder() else if (drawerOpen) closeDrawer()
    }

    // ---------------------------------------------------------------- UI

    private fun rounded(color: Int, r: Int, stroke: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dpf(r)
            if (stroke != 0) setStroke(dp(1), stroke)
        }
    }

    private fun buildUi() {
        root = FrameLayout(ctx)
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(col(0x66000000), col(0xB3000000))
        )

        // ---- home
        home = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(40), dp(18), dp(20))
        }

        header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(ctx)
        logo.setImageResource(R.drawable.ic_logo)
        header.addView(logo, LinearLayout.LayoutParams(dp(32), dp(32)))
        val brand = TextView(ctx).apply {
            text = "Y6L"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = 0.2f
            setPadding(dp(10), 0, 0, 0)
        }
        header.addView(brand, LinearLayout.LayoutParams(WRAP, WRAP))
        home.addView(header, LinearLayout.LayoutParams(MATCH, WRAP).apply { leftMargin = dp(6) })

        clock = TextClock(ctx).apply {
            format12Hour = "HH:mm"
            format24Hour = "HH:mm"
            textSize = 76f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            setShadowLayer(10f, 0f, 2f, col(0x55000000))
        }
        home.addView(clock, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            topMargin = dp(14)
            leftMargin = dp(6)
        })

        dateClock = TextClock(ctx).apply {
            format12Hour = "EEEE, d MMMM"
            format24Hour = "EEEE, d MMMM"
            textSize = 16f
            setTextColor(col(0xCCFFFFFF))
        }
        home.addView(dateClock, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(8) })

        folderBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        home.addView(folderBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(22) })

        home.addView(View(ctx), LinearLayout.LayoutParams(1, 0, 1f))

        hint = TextView(ctx).apply {
            text = "Свайп вверх — все приложения"
            textSize = 12f
            setTextColor(col(0x99FFFFFF))
            gravity = Gravity.CENTER
        }
        home.addView(hint, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })

        dockBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(88)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = rounded(col(0x33FFFFFF), 32, col(0x22FFFFFF))
        }
        home.addView(dockBar, LinearLayout.LayoutParams(MATCH, WRAP))

        ObjectAnimator.ofFloat(hint, View.TRANSLATION_Y, 0f, -dpf(6)).apply {
            duration = 1000
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }

        // ---- folder overlay
        folderOverlay = FrameLayout(ctx)
        folderOverlay.visibility = View.GONE
        dim = View(ctx)
        dim.setBackgroundColor(col(0xB3000000))
        dim.setOnClickListener { closeFolder() }
        panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = rounded(col(0xF21A1D2B), 32, col(0x22FFFFFF))
            setPadding(dp(18), dp(18), dp(18), dp(14))
            elevation = dpf(24)
        }
        folderTitle = TextView(ctx).apply {
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        folderScroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        folderGrid = GridLayout(ctx)
        folderGrid.columnCount = 4
        folderScroll.addView(folderGrid, FrameLayout.LayoutParams(MATCH, WRAP))
        panel.addView(folderTitle, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            bottomMargin = dp(10)
            leftMargin = dp(4)
        })
        panel.addView(folderScroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        folderOverlay.addView(dim, FrameLayout.LayoutParams(MATCH, MATCH))
        folderOverlay.addView(
            panel,
            FrameLayout.LayoutParams(sw - dp(32), (sh * 0.6f).toInt(), Gravity.CENTER)
        )

        // ---- drawer
        drawer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            isClickable = true
        }
        val r = dpf(28)
        drawer.background = GradientDrawable().apply {
            setColor(col(0xF50B0D17))
            setCornerRadii(floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f))
        }
        val pillBox = FrameLayout(ctx)
        pillBox.setOnClickListener { closeDrawer() }
        val pill = View(ctx)
        pill.background = rounded(col(0x55FFFFFF), 3)
        pillBox.addView(pill, FrameLayout.LayoutParams(dp(44), dp(5), Gravity.CENTER))
        drawer.addView(pillBox, LinearLayout.LayoutParams(MATCH, dp(28)))

        search = EditText(ctx).apply {
            hint = "Поиск приложений"
            setHintTextColor(col(0x88FFFFFF))
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
            background = rounded(col(0x22FFFFFF), 24)
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {
                applyFilter(s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        search.setOnEditorActionListener { _, _, _ ->
            hideKeyboard()
            if (search.text.isNotBlank() && shown.isNotEmpty()) {
                launch(shown[0], search)
            }
            true
        }
        drawer.addView(search, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(4)
            bottomMargin = dp(12)
        })

        adapter = DrawerAdapter()
        grid = GridView(ctx).apply {
            numColumns = 4
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = dp(10)
            setSelector(ColorDrawable(Color.TRANSPARENT))
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(24))
            setClipToPadding(false)
        }
        grid.adapter = adapter
        drawer.addView(grid, LinearLayout.LayoutParams(MATCH, 0, 1f))

        root.addView(home, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(folderOverlay, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(drawer, FrameLayout.LayoutParams(MATCH, MATCH))

        root.setOnApplyWindowInsetsListener { _, ins ->
            val t = ins.systemWindowInsetTop
            val b = ins.systemWindowInsetBottom
            home.setPadding(dp(18), t + dp(16), dp(18), b + dp(16))
            drawer.setPadding(dp(16), t + dp(2), dp(16), b)
            ins
        }
    }

    // ---------------------------------------------------------------- data

    private fun loadApps() {
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = pm.queryIntentActivities(q, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { ri ->
                AppItem(
                    ri.loadLabel(pm).toString(),
                    ri.activityInfo.packageName,
                    ComponentName(ri.activityInfo.packageName, ri.activityInfo.name),
                    ri.loadIcon(pm),
                    ri.activityInfo.applicationInfo.category
                )
            }
            .sortedBy { it.label.lowercase() }
        shown = apps
    }

    private fun reload() {
        if (folderOpen) closeFolder()
        loadApps()
        refreshFolders()
        refreshDock()
        applyFilter(search.text.toString())
    }

    private fun appsFor(f: FolderDef): List<AppItem> {
        val used = folders.mapNotNull { it.cats }.flatten().toSet()
        return if (f.cats != null) apps.filter { it.cat in f.cats } else apps.filter { it.cat !in used }
    }

    private fun iconOf(a: AppItem): Drawable {
        return a.icon.constantState?.newDrawable(resources)?.mutate() ?: a.icon
    }

    private fun applyFilter(q: String) {
        val s = q.trim().lowercase()
        shown = if (s.isEmpty()) apps else apps.filter { it.label.lowercase().contains(s) }
        adapter.notifyDataSetChanged()
    }

    private fun pins(): MutableList<String> {
        return (prefs.getString("pins", "") ?: "").split(",").filter { it.isNotEmpty() }.toMutableList()
    }

    private fun togglePin(a: AppItem) {
        val l = pins()
        if (l.contains(a.pkg)) {
            l.remove(a.pkg)
            Toast.makeText(ctx, "Убрано из дока", Toast.LENGTH_SHORT).show()
        } else {
            if (l.size >= 5) {
                Toast.makeText(ctx, "Док полон (макс. 5)", Toast.LENGTH_SHORT).show()
                return
            }
            l.add(a.pkg)
            Toast.makeText(ctx, "Закреплено в доке", Toast.LENGTH_SHORT).show()
        }
        prefs.edit().putString("pins", l.joinToString(",")).apply()
        refreshDock()
        dockBar.scaleX = 0.92f
        dockBar.animate().scaleX(1f).setDuration(450).setInterpolator(OvershootInterpolator(3f)).start()
    }

    // ---------------------------------------------------------------- cells

    private fun press(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(110)
                        .setInterpolator(PathInterpolator(0.2f, 0f, 0.2f, 1f)).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(420)
                        .setInterpolator(OvershootInterpolator(3f)).start()
            }
            false
        }
    }

    private fun makeCell(withLabel: Boolean): LinearLayout {
        val c = LinearLayout(ctx)
        c.orientation = LinearLayout.VERTICAL
        c.gravity = Gravity.CENTER
        c.setPadding(dp(2), dp(6), dp(2), dp(4))
        val ic = ImageView(ctx)
        c.addView(ic, LinearLayout.LayoutParams(dp(54), dp(54)))
        val tv = TextView(ctx).apply {
            textSize = 11f
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 2f, col(0x99000000))
        }
        tv.visibility = if (withLabel) View.VISIBLE else View.GONE
        c.addView(tv, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(5) })
        press(c)
        return c
    }

    private fun bindCell(cell: LinearLayout, a: AppItem) {
        cell.animate().cancel()
        cell.alpha = 1f
        cell.scaleX = 1f
        cell.scaleY = 1f
        cell.translationY = 0f
        (cell.getChildAt(0) as ImageView).setImageDrawable(iconOf(a))
        (cell.getChildAt(1) as TextView).text = a.label
        cell.setOnClickListener { launch(a, cell) }
        cell.setOnLongClickListener {
            togglePin(a)
            true
        }
    }

    private fun launch(a: AppItem, v: View) {
        try {
            val i = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(a.cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            val o = ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height)
            startActivity(i, o.toBundle())
        } catch (e: Exception) {
            Toast.makeText(ctx, "Не удалось открыть", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------- home content

    private fun refreshDock() {
        dockBar.removeAllViews()
        val list = pins().mapNotNull { p -> apps.firstOrNull { it.pkg == p } }
        if (list.isEmpty()) {
            val t = TextView(ctx).apply {
                text = "Удерживай иконку, чтобы закрепить её здесь"
                textSize = 13f
                setTextColor(col(0x99FFFFFF))
                gravity = Gravity.CENTER
            }
            dockBar.addView(t, LinearLayout.LayoutParams(WRAP, WRAP))
        } else {
            list.forEach { a ->
                val c = makeCell(false)
                bindCell(c, a)
                dockBar.addView(c, LinearLayout.LayoutParams(dp(62), WRAP))
            }
        }
    }

    private fun refreshFolders() {
        folderBox.removeAllViews()
        cardViews.clear()
        var row: LinearLayout? = null
        folders.forEachIndexed { i, f ->
            if (i % 2 == 0) {
                row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                folderBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
            val list = appsFor(f)
            val card = makeFolderCard(f, list)
            cardViews.add(card)
            row!!.addView(card, LinearLayout.LayoutParams(0, dp(170), 1f).apply {
                setMargins(dp(7), dp(7), dp(7), dp(7))
            })
        }
    }

    private fun makeFolderCard(f: FolderDef, list: List<AppItem>): LinearLayout {
        val card = LinearLayout(ctx)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(16), dp(16), dp(16), dp(14))
        card.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(f.c1, f.c2)
        ).apply {
            cornerRadius = dpf(30)
            alpha = 235
        }
        card.elevation = dpf(8)

        val g = GridLayout(ctx)
        g.columnCount = 2
        list.take(4).forEach { a ->
            val iv = ImageView(ctx)
            iv.setImageDrawable(iconOf(a))
            g.addView(iv, GridLayout.LayoutParams().apply {
                width = dp(40)
                height = dp(40)
                setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        card.addView(g, LinearLayout.LayoutParams(WRAP, WRAP))
        card.addView(View(ctx), LinearLayout.LayoutParams(1, 0, 1f))

        val title = TextView(ctx).apply {
            text = f.name
            textSize = 18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        card.addView(title, LinearLayout.LayoutParams(WRAP, WRAP))
        val cnt = TextView(ctx).apply {
            text = "${list.size} прил."
            textSize = 12f
            setTextColor(col(0xCCFFFFFF))
        }
        card.addView(cnt, LinearLayout.LayoutParams(WRAP, WRAP))

        if (list.isEmpty()) card.alpha = 0.55f
        press(card)
        card.setOnClickListener {
            if (list.isEmpty()) {
                Toast.makeText(ctx, "Тут пока пусто", Toast.LENGTH_SHORT).show()
            } else {
                openFolder(card, f, list)
            }
        }
        return card
    }

    private fun intro() {
        val items = listOf<View>(header, clock, dateClock) + cardViews + listOf<View>(dockBar)
        items.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationY = dpf(46)
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay(100L + i * 75L).setDuration(650)
                .setInterpolator(PathInterpolator(0.16f, 1f, 0.3f, 1f)).start()
        }
        hint.alpha = 0f
        hint.animate().alpha(1f).setStartDelay(900).setDuration(600).start()
    }

    // ---------------------------------------------------------------- folder

    private fun panelDelta(card: View): FloatArray {
        val a = IntArray(2)
        val o = IntArray(2)
        card.getLocationOnScreen(a)
        folderOverlay.getLocationOnScreen(o)
        val cx = a[0] + card.width / 2f
        val cy = a[1] + card.height / 2f
        val px = o[0] + panel.left + panel.width / 2f
        val py = o[1] + panel.top + panel.height / 2f
        val sx = card.width / panel.width.toFloat()
        val sy = card.height / panel.height.toFloat()
        return floatArrayOf(cx - px, cy - py, sx, sy)
    }

    private fun openFolder(card: View, f: FolderDef, list: List<AppItem>) {
        if (folderOpen || drawerOpen) return
        folderOpen = true
        openCard = card
        folderTitle.text = f.name
        folderGrid.removeAllViews()
        val cw = (sw - dp(32) - dp(36)) / 4
        list.forEachIndexed { i, a ->
            val cell = makeCell(true)
            bindCell(cell, a)
            folderGrid.addView(cell, GridLayout.LayoutParams().apply {
                width = cw
                height = WRAP
                bottomMargin = dp(8)
            })
            if (i < 16) {
                cell.alpha = 0f
                cell.scaleX = 0.3f
                cell.scaleY = 0.3f
                cell.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(180L + i * 30L).setDuration(420)
                    .setInterpolator(OvershootInterpolator(2f)).start()
            }
        }
        folderScroll.scrollTo(0, 0)

        panel.animate().cancel()
        dim.animate().cancel()
        folderOverlay.visibility = View.VISIBLE
        dim.alpha = 0f
        panel.alpha = 0f
        panel.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                panel.viewTreeObserver.removeOnPreDrawListener(this)
                val d = panelDelta(card)
                panel.translationX = d[0]
                panel.translationY = d[1]
                panel.scaleX = d[2]
                panel.scaleY = d[3]
                panel.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(520).setInterpolator(PathInterpolator(0.2f, 0.9f, 0.2f, 1f)).start()
                // alpha is a separate quick fade
                ObjectAnimator.ofFloat(panel, View.ALPHA, 0f, 1f).apply {
                    duration = 200
                    start()
                }
                return true
            }
        })
        dim.animate().alpha(1f).setDuration(320).start()
        home.animate().scaleX(0.93f).scaleY(0.93f).alpha(0.35f).setDuration(380)
            .setInterpolator(PathInterpolator(0.2f, 0.9f, 0.2f, 1f)).start()
    }

    private fun closeFolder() {
        if (!folderOpen) return
        folderOpen = false
        val card = openCard
        panel.animate().cancel()
        var tx = 0f
        var ty = 0f
        var sx = 0.9f
        var sy = 0.9f
        if (card != null && card.isAttachedToWindow) {
            val d = panelDelta(card)
            tx = d[0]; ty = d[1]; sx = d[2]; sy = d[3]
        }
        panel.animate().translationX(tx).translationY(ty).scaleX(sx).scaleY(sy).alpha(0f)
            .setDuration(380).setInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f))
            .withEndAction {
                if (!folderOpen) {
                    folderOverlay.visibility = View.GONE
                    panel.translationX = 0f
                    panel.translationY = 0f
                    panel.scaleX = 1f
                    panel.scaleY = 1f
                    panel.alpha = 1f
                }
            }.start()
        dim.animate().alpha(0f).setDuration(340).start()
        if (!drawerOpen) {
            home.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420)
                .setInterpolator(PathInterpolator(0.2f, 0.9f, 0.2f, 1f)).start()
        }
    }

    // ---------------------------------------------------------------- drawer

    private fun hgt(): Float = maxOf(root.height, sh).toFloat()

    private fun gridAtTop(): Boolean {
        if (grid.childCount == 0) return true
        return grid.firstVisiblePosition == 0 && grid.getChildAt(0).top >= grid.paddingTop - 1
    }

    private fun hideKeyboard() {
        val im = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        im.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun openDrawer() {
        if (drawerOpen || folderOpen) return
        drawerOpen = true
        stagger = true
        search.setText("")
        applyFilter("")
        grid.setSelection(0)
        drawer.animate().cancel()
        drawer.visibility = View.VISIBLE
        drawer.translationY = hgt()
        drawer.animate().translationY(0f).setDuration(480)
            .setInterpolator(PathInterpolator(0.16f, 1f, 0.3f, 1f)).start()
        home.animate().scaleX(0.9f).scaleY(0.9f).alpha(0.2f).setDuration(420)
            .setInterpolator(PathInterpolator(0.2f, 0.9f, 0.2f, 1f)).start()
        drawer.postDelayed({ stagger = false }, 950)
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        hideKeyboard()
        drawer.animate().cancel()
        drawer.animate().translationY(hgt()).setDuration(340)
            .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction {
                if (!drawerOpen) {
                    drawer.visibility = View.GONE
                    search.setText("")
                }
            }.start()
        home.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420)
            .setInterpolator(PathInterpolator(0.2f, 0.9f, 0.2f, 1f)).start()
    }

    private fun closeAll() {
        if (folderOpen) closeFolder()
        if (drawerOpen) closeDrawer()
    }

    private inner class DrawerAdapter : BaseAdapter() {
        override fun getCount(): Int = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val cell = (convertView as? LinearLayout) ?: makeCell(true)
            bindCell(cell, shown[position])
            if (stagger) {
                cell.alpha = 0f
                cell.scaleX = 0.5f
                cell.scaleY = 0.5f
                cell.translationY = dpf(36)
                cell.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setStartDelay((position % 24) * 18L + 120L).setDuration(420)
                    .setInterpolator(OvershootInterpolator(1.6f)).start()
            }
            return cell
        }
    }
}
