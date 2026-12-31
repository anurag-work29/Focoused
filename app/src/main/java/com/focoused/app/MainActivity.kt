package com.focoused.app

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.focoused.app.webview.InstagramSession

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) =
        super.attachBaseContext(EnglishLocale.wrap(newBase))

    private lateinit var session: InstagramSession
    private var notice: Toast? = null

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        session.onMediaResult(it.resultCode, it.data)
    }
    private val capturePermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        session.onCapturePermissionsResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Focoused)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val frame = FrameLayout(this)
        val webContainer = FrameLayout(this)
        val progress = ProgressBar(this)
        val error = TextView(this).apply { gravity = Gravity.CENTER }
        val retry = Button(this).apply { setText(R.string.try_again) }
        val errorPanel = LinearLayout(this).apply {
            visibility = View.GONE
            val inset = (24 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset, inset, inset)
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(error)
            addView(retry)
        }
        frame.addView(webContainer, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        frame.addView(progress, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        frame.addView(errorPanel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        ViewCompat.setOnApplyWindowInsetsListener(frame) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            if (view.paddingLeft != bars.left || view.paddingTop != bars.top ||
                view.paddingRight != bars.right || view.paddingBottom != bars.bottom
            ) view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val back = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = session.back()
        }
        onBackPressedDispatcher.addCallback(this, back)
        session = InstagramSession(
            activity = this,
            container = webContainer,
            pickMedia = { picker.launch(it) },
            requestCapturePermissions = { capturePermissions.launch(it) },
            notify = { message ->
                notice?.cancel()
                notice = Toast.makeText(this, message, Toast.LENGTH_SHORT).also(Toast::show)
            },
            updateScreen = { loading, failure, canGoBack ->
                error.text = failure
                errorPanel.visibility = if (failure == null) View.GONE else View.VISIBLE
                progress.visibility = if (loading) View.VISIBLE else View.GONE
                webContainer.visibility = if (loading || failure != null) View.INVISIBLE else View.VISIBLE
                back.isEnabled = canGoBack
            }
        )
        retry.setOnClickListener { session.retry() }
        setContentView(frame)
        session.start(savedInstanceState?.getBundle("instagramWebView"))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val state = Bundle().also(session::saveState)
        if (!state.isEmpty) outState.putBundle("instagramWebView", state)
    }

    override fun onStart() {
        super.onStart()
        session.setForeground(true)
    }

    override fun onResume() {
        super.onResume()
        session.resume()
    }

    override fun onPause() {
        session.pause()
        super.onPause()
    }

    override fun onStop() {
        session.setForeground(false)
        super.onStop()
    }

    override fun onDestroy() {
        notice?.cancel()
        session.destroy()
        super.onDestroy()
    }
}
