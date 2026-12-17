package com.nijer.privatechat

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Private Chat — Android side (user-er phone).
 * Flow: PIN set (prothombar) -> PIN lock (nil dot shoho) ->
 *       one-time Supabase login -> chat.
 * Notification nai. Oporjon online hole lock screen-e ar chat
 * header-e nil dot dekhabe.
 */
class MainActivity : Activity() {

    private lateinit var client: SupabaseClient
    private lateinit var prefs: SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var screen = ""
    private var backgroundAt = 0L
    private var iAmTyping = false
    private var refreshing = false
    private var lastRenderKey = ""
    private var wrongPinCount = 0

    // Dynamic view gulo
    private var lockDot: View? = null
    private var lockPresenceText: TextView? = null
    private var headName: TextView? = null
    private var headStatus: TextView? = null
    private var headDot: View? = null
    private var avatarLetter: TextView? = null
    private var messagesLayout: LinearLayout? = null
    private var messagesScroll: ScrollView? = null
    private var msgInput: EditText? = null

    companion object {
        private const val POLL_MS = 2000L
        private const val HEARTBEAT_MS = 10000L
        private const val LOCK_POLL_MS = 3000L
        private const val RELOCK_AFTER_MS = 60000L
        private val TEAL = Color.parseColor("#075E54")
        private val TEAL_LIGHT = Color.parseColor("#128C7E")
        private val CHAT_BG = Color.parseColor("#ECE5DD")
        private val BUBBLE_ME = Color.parseColor("#DCF8C6")
        private val BLUE_DOT = Color.parseColor("#2196F3")
        private val GREY_DOT = Color.parseColor("#BDBDBD")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = SupabaseClient(this)
        prefs = getSharedPreferences("private_chat", Context.MODE_PRIVATE)
        window.statusBarColor = TEAL
        if (pinIsSet()) showLockScreen() else showPinSetScreen()
    }

    override fun onPause() {
        super.onPause()
        backgroundAt = System.currentTimeMillis()
        handler.removeCallbacksAndMessages(null)
        if (iAmTyping) {
            iAmTyping = false
            executor.execute { runCatching { client.heartbeat(false) } }
        }
    }

    override fun onResume() {
        super.onResume()
        if (screen == "chat" && backgroundAt > 0 &&
            System.currentTimeMillis() - backgroundAt > RELOCK_AFTER_MS && pinIsSet()
        ) {
            showLockScreen()
            return
        }
        startLoops()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        super.onDestroy()
    }

    // ---------------- Polling loops ----------------

    private fun startLoops() {
        handler.removeCallbacksAndMessages(null)
        when (screen) {
            "lock" -> {
                updateLockPresence()
                handler.postDelayed(object : Runnable {
                    override fun run() {
                        if (screen != "lock") return
                        updateLockPresence()
                        handler.postDelayed(this, LOCK_POLL_MS)
                    }
                }, LOCK_POLL_MS)
            }
            "chat" -> {
                heartbeat()
                refreshChat(first = true)
                handler.postDelayed(object : Runnable {
                    override fun run() {
                        if (screen != "chat") return
                        refreshChat(first = false)
                        handler.postDelayed(this, POLL_MS)
                    }
                }, POLL_MS)
                handler.postDelayed(object : Runnable {
                    override fun run() {
                        if (screen != "chat") return
                        heartbeat()
                        handler.postDelayed(this, HEARTBEAT_MS)
                    }
                }, HEARTBEAT_MS)
            }
        }
    }

    // ---------------- PIN ----------------

    private fun pinIsSet() = prefs.getString("pin_hash", null) != null

    private fun hashPin(salt: String, pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun setPin(pin: String) {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val salt = saltBytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString("pin_salt", salt)
            .putString("pin_hash", hashPin(salt, pin)).apply()
    }

    private fun checkPin(pin: String): Boolean {
        val salt = prefs.getString("pin_salt", "") ?: ""
        return hashPin(salt, pin) == prefs.getString("pin_hash", null)
    }

    // ---------------- UI helpers ----------------

    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp.dp.toFloat()
        }

    private fun dotView(sizeDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(sizeDp.dp, sizeDp.dp)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(GREY_DOT)
        }
    }

    private fun setDot(view: View?, online: Boolean) {
        (view?.background as? GradientDrawable)?.setColor(if (online) BLUE_DOT else GREY_DOT)
    }

    private fun label(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun input(hint: String, inputType: Int): EditText = EditText(this).apply {
        this.hint = hint
        this.inputType = inputType
        textSize = 16f
        setPadding(14.dp, 12.dp, 14.dp, 12.dp)
        background = roundedBg(Color.WHITE, 10).apply {
            setStroke(1.dp, Color.parseColor("#CCCCCC"))
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 6.dp }
    }

    private fun pinInput(hint: String): EditText =
        input(hint, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD).apply {
            gravity = Gravity.CENTER
            textSize = 26f
            letterSpacing = 0.4f
            imeOptions = EditorInfo.IME_ACTION_DONE
        }

    private fun primaryButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 16f
        setTextColor(Color.WHITE)
        background = roundedBg(TEAL_LIGHT, 10)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 50.dp
        ).apply { topMargin = 18.dp }
        setOnClickListener { onClick() }
    }

    /** PIN/login screen-er common card layout. */
    private fun centerCard(title: String, subtitle: String): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(TEAL)
            setPadding(24.dp, 24.dp, 24.dp, 24.dp)
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.WHITE, 16)
            setPadding(24.dp, 28.dp, 24.dp, 24.dp)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        card.addView(label(title, 22f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
        })
        card.addView(label(subtitle, 14f, Color.parseColor("#555555")).apply {
            gravity = Gravity.CENTER
            setPadding(0, 6.dp, 0, 10.dp)
        })
        if (!Config.isReady) {
            card.addView(label(
                "⚠️ Setup baki: Config.kt-te Supabase URL ar anon key bosano hoy ni.",
                13f, Color.parseColor("#664D03")
            ).apply {
                background = roundedBg(Color.parseColor("#FFF3CD"), 10)
                setPadding(12.dp, 10.dp, 12.dp, 10.dp)
            })
        }
        root.addView(card)
        setContentView(root)
        return card
    }

    // ---------------- Screens ----------------

    private fun showPinSetScreen() {
        screen = "pinset"
        handler.removeCallbacksAndMessages(null)
        val card = centerCard(
            "🔒 Private Chat",
            "Prothombar ekta PIN set koro.\nErpor protibar app khulle ei PIN lagbe."
        )
        val pin1 = pinInput("Notun PIN (4–8 digit)")
        val pin2 = pinInput("PIN abar dao")
        val error = label("", 14f, Color.parseColor("#C62828")).apply {
            gravity = Gravity.CENTER
            setPadding(0, 10.dp, 0, 0)
        }
        card.addView(pin1)
        card.addView(pin2)
        card.addView(primaryButton("PIN Set Koro") {
            val p1 = pin1.text.toString().trim()
            val p2 = pin2.text.toString().trim()
            when {
                !p1.matches(Regex("[0-9]{4,8}")) ->
                    error.text = "PIN 4–8 digit-er number hote hobe."
                p1 != p2 -> error.text = "Duita PIN mile ni, abar dao."
                else -> {
                    setPin(p1)
                    afterUnlock()
                }
            }
        })
        card.addView(error)
    }

    private fun showLockScreen() {
        screen = "lock"
        iAmTyping = false
        val card = centerCard("🔒 Private Chat", "Chat dekhte PIN dao")

        // Nil dot: oporjon online kina, PIN dewar agei dekha jabe
        val presenceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 4.dp, 0, 14.dp)
        }
        lockDot = dotView(14)
        lockPresenceText = label("Online status check hocche…", 15f, Color.parseColor("#333333")).apply {
            setPadding(8.dp, 0, 0, 0)
        }
        presenceRow.addView(lockDot)
        presenceRow.addView(lockPresenceText)
        card.addView(presenceRow)

        val pinField = pinInput("••••")
        val error = label("", 14f, Color.parseColor("#C62828")).apply {
            gravity = Gravity.CENTER
            setPadding(0, 10.dp, 0, 0)
        }
        lateinit var unlockBtn: Button
        fun tryUnlock() {
            if (checkPin(pinField.text.toString().trim())) {
                wrongPinCount = 0
                afterUnlock()
            } else {
                wrongPinCount++
                pinField.text.clear()
                if (wrongPinCount >= 5) {
                    unlockBtn.isEnabled = false
                    error.text = "Onekbar vul PIN. 30 second opekkha koro."
                    handler.postDelayed({
                        unlockBtn.isEnabled = true
                        wrongPinCount = 0
                        error.text = ""
                    }, 30_000)
                } else {
                    error.text = "PIN vul hoyeche. Abar try koro."
                }
            }
        }
        unlockBtn = primaryButton("Unlock") { tryUnlock() }
        pinField.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) { tryUnlock(); true } else false
        }
        card.addView(pinField)
        card.addView(unlockBtn)
        card.addView(error)
        startLoops()
    }

    private fun updateLockPresence() {
        if (!Config.isReady || !client.hasSession) {
            setDot(lockDot, false)
            lockPresenceText?.text =
                if (client.hasSession) "Setup baki ache"
                else "Login korar por online status ekhane dekhabe"
            return
        }
        executor.execute {
            val other = runCatching { client.fetchOtherPresence() }.getOrNull()
            runOnUiThread {
                if (screen != "lock") return@runOnUiThread
                setDot(lockDot, other?.isOnline == true)
                lockPresenceText?.text = when {
                    other == null -> "Partner — Offline"
                    other.isOnline -> "${other.displayName} — Online ache"
                    else -> "${other.displayName} — Offline"
                }
            }
        }
    }

    private fun afterUnlock() {
        if (Config.isReady && client.hasSession) showChatScreen()
        else showLoginScreen()
    }

    private fun showLoginScreen() {
        screen = "login"
        handler.removeCallbacksAndMessages(null)
        val card = centerCard(
            "Login",
            "Shudhu prothombar lagbe. Erpor PIN dilei chat khulbe."
        )
        val nameField = input("Tomar naam (oporjon dekhbe)", InputType.TYPE_CLASS_TEXT)
        nameField.setText(client.displayName)
        val emailField = input(
            "Email",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        )
        val passField = input(
            "Password",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        )
        val error = label("", 14f, Color.parseColor("#C62828")).apply {
            gravity = Gravity.CENTER
            setPadding(0, 10.dp, 0, 0)
        }
        lateinit var loginBtn: Button
        loginBtn = primaryButton("Login Koro") {
            val name = nameField.text.toString().trim()
            val email = emailField.text.toString().trim()
            val password = passField.text.toString()
            when {
                !Config.isReady ->
                    error.text = "Age setup shesh hote hobe (Supabase URL/key bosbe)."
                name.isEmpty() || email.isEmpty() || password.isEmpty() ->
                    error.text = "Naam, email, password — shob dao."
                else -> {
                    loginBtn.isEnabled = false
                    error.text = "Login hocche…"
                    executor.execute {
                        try {
                            client.login(email, password)
                            client.displayName = name
                            runOnUiThread { showChatScreen() }
                        } catch (e: Exception) {
                            runOnUiThread {
                                loginBtn.isEnabled = true
                                error.text = "Login hoy ni: ${e.message}"
                            }
                        }
                    }
                }
            }
        }
        card.addView(nameField)
        card.addView(emailField)
        card.addView(passField)
        card.addView(loginBtn)
        card.addView(error)
    }

    private fun showChatScreen() {
        screen = "chat"
        lastRenderKey = ""
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(CHAT_BG)
        }

        // Header: naam + nil dot + status + button gulo
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(TEAL)
            setPadding(14.dp, 10.dp, 6.dp, 10.dp)
        }
        val avatarBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(42.dp, 42.dp)
        }
        avatarLetter = label("?", 18f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(TEAL_LIGHT)
            }
            layoutParams = FrameLayout.LayoutParams(40.dp, 40.dp)
        }
        headDot = dotView(13).apply {
            layoutParams = FrameLayout.LayoutParams(13.dp, 13.dp).apply {
                gravity = Gravity.BOTTOM or Gravity.END
            }
            (background as GradientDrawable).setStroke(2.dp, TEAL)
        }
        avatarBox.addView(avatarLetter)
        avatarBox.addView(headDot)
        header.addView(avatarBox)

        val headText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { leftMargin = 10.dp }
        }
        headName = label("Partner", 17f, Color.WHITE, bold = true)
        headStatus = label("…", 13f, Color.parseColor("#D9EDE8"))
        headText.addView(headName)
        headText.addView(headStatus)
        header.addView(headText)

        fun headerButton(symbol: String, desc: String, onClick: () -> Unit): Button =
            Button(this).apply {
                text = symbol
                contentDescription = desc
                textSize = 18f
                setTextColor(Color.WHITE)
                background = null
                minWidth = 44.dp
                minimumWidth = 44.dp
                setPadding(4.dp, 4.dp, 4.dp, 4.dp)
                setOnClickListener { onClick() }
            }
        header.addView(headerButton("🔗", "Wife-er link share koro") { shareWifeLink() })
        header.addView(headerButton("🔒", "Lock koro") { showLockScreen() })
        header.addView(headerButton("⏻", "Logout") {
            AlertDialog.Builder(this)
                .setMessage("Logout korba? Abar email/password diye login korte hobe.")
                .setPositiveButton("Logout") { _, _ ->
                    client.logout()
                    showLoginScreen()
                }
                .setNegativeButton("Na", null)
                .show()
        })
        root.addView(header)

        // Messages
        messagesLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(10.dp, 14.dp, 10.dp, 14.dp)
        }
        messagesScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            addView(messagesLayout)
        }
        root.addView(messagesScroll)

        // Composer
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setBackgroundColor(Color.parseColor("#F0F0F0"))
            setPadding(10.dp, 8.dp, 10.dp, 8.dp)
        }
        msgInput = EditText(this).apply {
            hint = "Message lekho…"
            textSize = 16f
            maxLines = 4
            setPadding(16.dp, 11.dp, 16.dp, 11.dp)
            background = roundedBg(Color.WHITE, 22)
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    setTyping(!s.isNullOrBlank())
                    handler.removeCallbacks(typingOffRunnable)
                    handler.postDelayed(typingOffRunnable, 3000)
                }
            })
        }
        composer.addView(msgInput)
        composer.addView(Button(this).apply {
            text = "➤"
            textSize = 18f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(TEAL_LIGHT)
            }
            layoutParams = LinearLayout.LayoutParams(46.dp, 46.dp).apply {
                leftMargin = 8.dp
            }
            setOnClickListener { sendMessage() }
        })
        root.addView(composer)

        setContentView(root)
        startLoops()
    }

    private val typingOffRunnable = Runnable { setTyping(false) }

    private fun setTyping(on: Boolean) {
        if (iAmTyping == on) return
        iAmTyping = on
        heartbeat()
    }

    private fun heartbeat() {
        if (screen != "chat") return
        val typing = iAmTyping
        executor.execute { runCatching { client.heartbeat(typing) } }
    }

    private fun refreshChat(first: Boolean) {
        if (screen != "chat" || refreshing) return
        refreshing = true
        executor.execute {
            try {
                val messages = client.fetchMessages()
                val other = client.fetchOtherPresence()
                val hasUnseen = messages.any { it.senderId != client.uid && !it.seen }
                if (hasUnseen) runCatching { client.markSeen() }
                runOnUiThread {
                    refreshing = false
                    if (screen != "chat") return@runOnUiThread
                    headName?.text = other?.displayName ?: "Partner"
                    avatarLetter?.text = (other?.displayName ?: "P")
                        .firstOrNull()?.uppercase() ?: "P"
                    setDot(headDot, other?.isOnline == true)
                    headStatus?.text = when {
                        other == null -> "Offline"
                        other.isOnline && other.isTyping -> "typing…"
                        other.isOnline -> "Online"
                        else -> "Offline • last seen " +
                            SimpleDateFormat("h:mm a", Locale.getDefault())
                                .format(Date(other.lastSeenMs))
                    }
                    val key = messages.joinToString("|") { "${it.id}:${it.seen}" }
                    if (key != lastRenderKey) {
                        lastRenderKey = key
                        renderMessages(messages, first)
                    }
                }
            } catch (e: SupabaseClient.SessionExpiredException) {
                runOnUiThread {
                    refreshing = false
                    if (screen == "chat") showLoginScreen()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    refreshing = false
                    if (screen == "chat") headStatus?.text = "Net problem… abar try hocche"
                }
            }
        }
    }

    private fun renderMessages(messages: List<SupabaseClient.Message>, first: Boolean) {
        val layout = messagesLayout ?: return
        val scroll = messagesScroll ?: return
        val nearBottom = scroll.scrollY + scroll.height >=
            (layout.height - 160.dp).coerceAtLeast(0)
        layout.removeAllViews()
        if (messages.isEmpty()) {
            layout.addView(label(
                "Ekhono kono message nai.\nProthom message-ta pathao 💬",
                14f, Color.parseColor("#666666")
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, 40.dp, 0, 0)
            })
            return
        }
        val maxBubbleWidth = (resources.displayMetrics.widthPixels * 0.78).toInt()
        var lastDay = ""
        for (m in messages) {
            val day = dayLabel(m.createdAtMs)
            if (day != lastDay) {
                lastDay = day
                layout.addView(label(day, 12f, Color.parseColor("#555555")).apply {
                    gravity = Gravity.CENTER
                    background = roundedBg(Color.parseColor("#FDF3C6"), 8)
                    setPadding(12.dp, 4.dp, 12.dp, 4.dp)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        topMargin = 8.dp
                        bottomMargin = 8.dp
                    }
                })
            }
            val mine = m.senderId == client.uid
            val bubble = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg(if (mine) BUBBLE_ME else Color.WHITE, 10)
                setPadding(10.dp, 7.dp, 10.dp, 5.dp)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = if (mine) Gravity.END else Gravity.START
                    topMargin = 2.dp
                    bottomMargin = 2.dp
                }
            }
            bubble.addView(label(m.body, 15.5f, Color.parseColor("#111111")).apply {
                maxWidth = maxBubbleWidth
            })
            val time = SimpleDateFormat("h:mm a", Locale.getDefault())
                .format(Date(m.createdAtMs))
            val ticks = if (mine) (if (m.seen) "  ✓✓" else "  ✓") else ""
            bubble.addView(label(
                time + ticks, 11f,
                if (mine && m.seen) BLUE_DOT else Color.parseColor("#777777")
            ).apply { gravity = Gravity.END })
            layout.addView(bubble)
        }
        if (first || nearBottom) {
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun dayLabel(ms: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        val today = Calendar.getInstance()
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        fun sameDay(a: Calendar, b: Calendar) =
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay(cal, today) -> "Aaj"
            sameDay(cal, yesterday) -> "Gotokal"
            else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(ms))
        }
    }

    private fun sendMessage() {
        val body = msgInput?.text?.toString()?.trim().orEmpty()
        if (body.isEmpty()) return
        msgInput?.text?.clear()
        setTyping(false)
        executor.execute {
            try {
                client.sendMessage(body)
                runOnUiThread {
                    lastRenderKey = ""
                    refreshChat(first = false)
                    messagesScroll?.post {
                        messagesScroll?.fullScroll(View.FOCUS_DOWN)
                    }
                }
            } catch (e: SupabaseClient.SessionExpiredException) {
                runOnUiThread { showLoginScreen() }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "Message jay ni. Net check kore abar pathao.",
                        Toast.LENGTH_LONG
                    ).show()
                    msgInput?.setText(body)
                }
            }
        }
    }

    /** Wife-er iPhone browser link: share ba copy. */
    private fun shareWifeLink() {
        val link = Config.WIFE_WEB_URL
        AlertDialog.Builder(this)
            .setTitle("Wife-er chat link")
            .setMessage(
                if (link.contains("YOUR-"))
                    "Link ekhono bosano hoy ni. Web chat host korar por ekhane real link asbe."
                else link
            )
            .setPositiveButton("Share koro") { _, _ ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Private Chat: $link")
                }
                startActivity(Intent.createChooser(intent, "Link pathao"))
            }
            .setNeutralButton("Copy koro") { _, _ ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Private Chat link", link))
                Toast.makeText(this, "Link copy hoyeche", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Bondho", null)
            .show()
    }
}
