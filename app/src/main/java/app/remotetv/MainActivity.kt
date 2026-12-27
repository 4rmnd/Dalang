package app.remotetv

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Pairing screen: shows how to reach the remote from a phone. The remote itself runs in RemoteService, with or
 * without this screen, but a new phone can only be paired while this screen is open.
 */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var addressView: TextView
    private lateinit var pinView: TextView
    private lateinit var phonesView: TextView
    private lateinit var qrView: ImageView
    private lateinit var forgetButton: Button
    private var confirmForget = false

    private val rotateTimer = object : Runnable {
        override fun run() {
            Pairing.rotate()
            handler.postDelayed(this, Pairing.CODE_LIFETIME_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startService(Intent(this, RemoteService::class.java))

        fun text(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
        val grey = Color.parseColor("#9AA3B2")
        val title = text(34f, Color.WHITE, true).apply { this.text = "Remote HP" }
        val hint = text(20f, grey).apply {
            this.text = "Pindai QR dengan kamera HP (satu Wi-Fi dengan TV), atau ketik alamat ini:"
        }
        qrView = ImageView(this)
        addressView = text(40f, Color.parseColor("#7FD1FF"), true)
        pinView = text(40f, Color.WHITE, true)
        val note = text(17f, grey).apply {
            this.text = "PIN berganti tiap 2 menit dan setiap kali dipakai. HP yang sudah terpasang tidak perlu PIN lagi."
        }
        phonesView = text(18f, grey)
        forgetButton = Button(this).apply {
            text = "Lupakan semua HP"
            setOnClickListener { onForget() }
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#1E2430"))
            setPadding(60, 10, 60, 10)
            listOf<View>(title, hint, qrView, addressView, pinView, note, phonesView, forgetButton).forEach {
                val lp = when {
                    it === qrView -> LinearLayout.LayoutParams(300, 300).apply { gravity = Gravity.CENTER_HORIZONTAL }
                    it === forgetButton -> LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL }
                    else -> LinearLayout.LayoutParams(-1, -2)
                }
                lp.topMargin = 10
                addView(it, lp)
            }
        })
    }

    override fun onResume() {
        super.onResume()
        Pairing.open = true
        Pairing.onChange = { refresh() }
        handler.removeCallbacks(rotateTimer)
        rotateTimer.run() // a fresh PIN every time the screen opens
        forgetButton.requestFocus()
    }

    override fun onPause() {
        Pairing.open = false
        Pairing.onChange = null
        handler.removeCallbacksAndMessages(null)
        super.onPause()
    }

    private fun onForget() {
        if (!confirmForget) {
            confirmForget = true
            forgetButton.text = "Yakin? Tekan lagi untuk menghapus"
            handler.postDelayed({ confirmForget = false; forgetButton.text = "Lupakan semua HP" }, 5000)
        } else {
            confirmForget = false
            forgetButton.text = "Lupakan semua HP"
            Pairing.forgetAll(this)
        }
    }

    // The service picks its port a moment after it starts, so look again until it is ready
    private fun refresh() {
        val address = RemoteService.address(this)
        phonesView.text = "HP terpasang: ${Pairing.phoneCount(this)}"
        if (address == null) {
            addressView.text = "Menyiapkan…"
            pinView.text = ""
            handler.postDelayed({ refresh() }, 1000)
        } else {
            addressView.text = address
            pinView.text = "PIN  ${Pairing.code}"
            qrView.setImageBitmap(qrCode("$address/#pin=${Pairing.code}"))
        }
    }

    // White background, black modules, generous quiet zone so a phone camera reads it from across the room
    private fun qrCode(content: String): Bitmap {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 300, 300, mapOf(EncodeHintType.MARGIN to 2))
        val w = matrix.width
        val pixels = IntArray(w * matrix.height) { if (matrix[it % w, it / w]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, w, matrix.height, Bitmap.Config.ARGB_8888)
    }
}
