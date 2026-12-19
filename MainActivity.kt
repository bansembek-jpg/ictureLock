package com.example.bbpicturelock

import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import kotlin.math.min
import kotlin.random.Random

class MainActivity : Activity() {
    private lateinit var game: PictureLockView
    private lateinit var status: TextView
    private lateinit var setupButton: Button
    private val prefs by lazy { getSharedPreferences("bb_lock", MODE_PRIVATE) }
    private var photoUri: Uri? = null
    private var secretNumber = 7
    private var targetX = .5f
    private var targetY = .5f
    private var configured = false

    private val photoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            photoUri = uri
            prefs.edit().putString("photo", uri.toString()).apply()
            game.setPhoto(uri)
            status.text = "Foto dipilih. Atur titik rahasia."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        photoUri = prefs.getString("photo", null)?.let { Uri.parse(it) }
        secretNumber = prefs.getInt("secret", 7)
        targetX = prefs.getFloat("tx", .5f)
        targetY = prefs.getFloat("ty", .5f)
        configured = prefs.getBoolean("configured", false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(5, 17, 29))
            setPadding(18, 18, 18, 12)
        }
        val heading = TextView(this).apply {
            text = "BLACKBERRY  •  PICTURE PASSWORD"
            textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            letterSpacing = .08f
        }
        status = TextView(this).apply {
            text = if (configured) "Seret angka rahasia ke titik pada foto" else "Atur foto dan password gambar terlebih dahulu"
            textSize = 13f; setTextColor(Color.rgb(125, 207, 235)); gravity = Gravity.CENTER
            setPadding(4, 12, 4, 12)
        }
        game = PictureLockView(this) { success ->
            if (success) {
                status.text = "TERBUKA  •  Picture Password cocok"
                Toast.makeText(this, "Picture Password benar", Toast.LENGTH_SHORT).show()
            } else status.text = "Belum cocok. Coba lagi."
        }
        game.setTarget(targetX, targetY)
        photoUri?.let { game.setPhoto(it) }

        setupButton = Button(this).apply {
            text = "PENGATURAN PASSWORD"
            setOnClickListener { showSetup() }
        }
        root.addView(heading, LinearLayout.LayoutParams(-1, 48))
        root.addView(status, LinearLayout.LayoutParams(-1, 48))
        root.addView(game, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(setupButton, LinearLayout.LayoutParams(-1, 54))
        setContentView(root)
        game.setConfigured(configured, secretNumber)
    }

    private fun showSetup() {
        val choices = (1..25).map { it.toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Atur Picture Password")
            .setMessage("Pilih angka rahasia, lalu pilih foto dan sentuh titik rahasia pada foto.")
            .setItems(arrayOf("1. Pilih angka rahasia", "2. Pilih foto dari galeri", "3. Simpan titik rahasia")) { _, which ->
                when (which) {
                    0 -> AlertDialog.Builder(this).setTitle("Pilih angka rahasia")
                        .setItems(choices) { _, index ->
                            secretNumber = index + 1
                            prefs.edit().putInt("secret", secretNumber).apply()
                            status.text = "Angka rahasia disimpan: $secretNumber"
                        }.show()
                    1 -> photoPicker.launch(arrayOf("image/*"))
                    2 -> {
                        game.enableTargetSelection(true)
                        status.text = "Sentuh lokasi rahasia pada foto"
                    }
                }
            }.show()
    }

    fun saveTarget(x: Float, y: Float) {
        targetX = x.coerceIn(0f, 1f); targetY = y.coerceIn(0f, 1f)
        prefs.edit().putFloat("tx", targetX).putFloat("ty", targetY)
            .putBoolean("configured", photoUri != null).apply()
        configured = photoUri != null
        game.setConfigured(configured, secretNumber)
        status.text = if (configured) "Password tersimpan. Seret angka ke titik rahasia." else "Pilih foto terlebih dahulu."
    }
}

class PictureLockView(context: android.content.Context, private val result: (Boolean) -> Unit) : View(context) {
    private var bitmap: Bitmap? = null
    private var targetX = .5f
    private var targetY = .5f
    private var selectingTarget = false
    private var configured = false
    private var secret = 7
    private var numbers = (1..25).shuffled().toMutableList()
    private var dragging = -1
    private var dragX = 0f
    private var dragY = 0f
    private val paint = Paint( Paint.ANTI_ALIAS_FLAG )
    private val cellRects = mutableListOf<RectF>()
    private var imageRect = RectF()

    fun setPhoto(uri: Uri) {
        try { bitmap = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ -> decoder.isMutableRequired = false } }
        catch (_: Exception) { bitmap = null }
        invalidate()
    }
    fun setTarget(x: Float, y: Float) { targetX=x; targetY=y; invalidate() }
    fun setConfigured(value: Boolean, number: Int) { configured=value; secret=number; reshuffle(); invalidate() }
    fun enableTargetSelection(value: Boolean) { selectingTarget=value; invalidate() }

    private fun reshuffle() { numbers = (1..25).shuffled().toMutableList() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(8, 27, 43))
        val b = bitmap
        val top = height * .04f
        val bottom = height * .59f
        imageRect = RectF(0f, top, width.toFloat(), bottom)
        if (b != null) {
            val scale = maxOf(imageRect.width()/b.width, imageRect.height()/b.height)
            val w=b.width*scale; val h=b.height*scale
            val src=RectF((w-imageRect.width())/2, (h-imageRect.height())/2, (w+imageRect.width())/2, (h+imageRect.height())/2)
            canvas.save()
            canvas.clipRect(imageRect)
            canvas.drawBitmap(b, Rect(0,0,b.width,b.height), RectF(-src.left, top-src.top, -src.left+w, top-src.top+h), paint)
            canvas.drawRect(imageRect, Paint().apply { color=0x33000000 })
            if (selectingTarget) {
                paint.color=Color.YELLOW; paint.style=Paint.Style.STROKE; paint.strokeWidth=4f
                canvas.drawCircle(imageRect.left+targetX*imageRect.width(), imageRect.top+targetY*imageRect.height(), 18f, paint)
                paint.style=Paint.Style.FILL
            }
            canvas.restore()
        } else {
            paint.color=Color.rgb(24,55,76); canvas.drawRoundRect(imageRect, 16f,16f,paint)
            paint.color=Color.WHITE; paint.textSize=18f; paint.textAlign=Paint.Align.CENTER
            canvas.drawText("PILIH FOTO LATAR", width/2f, (top+bottom)/2f, paint)
        }
        val gridTop = height*.64f
        val gap=7f
        val cell=min((width-4*gap-24)/5f, (height*.31f-4*gap)/5f)
        val startX=(width-(cell*5+gap*4))/2f
        cellRects.clear()
        for (i in 0 until 25) {
            val row=i/5; val col=i%5
            val r=RectF(startX+col*(cell+gap), gridTop+row*(cell+gap), startX+col*(cell+gap)+cell, gridTop+row*(cell+gap)+cell)
            cellRects.add(r)
            paint.color=if(i==dragging) Color.rgb(20,145,190) else Color.rgb(18,65,91)
            canvas.drawRoundRect(r, 9f,9f,paint)
            if(i!=dragging) {
                paint.color=Color.WHITE; paint.textSize=cell*.38f; paint.textAlign=Paint.Align.CENTER
                canvas.drawText(numbers[i].toString(), r.centerX(), r.centerY()+cell*.13f, paint)
            }
        }
        if(dragging>=0) {
            paint.color=Color.WHITE; paint.textSize=cell*.4f; paint.textAlign=Paint.Align.CENTER
            canvas.drawText(numbers[dragging].toString(), dragX, dragY, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when(event.action) {
            MotionEvent.ACTION_DOWN -> {
                if(selectingTarget && imageRect.contains(event.x,event.y)) {
                    targetX=(event.x-imageRect.left)/imageRect.width()
                    targetY=(event.y-imageRect.top)/imageRect.height()
                    selectingTarget=false
                    (context as? MainActivity)?.saveTarget(targetX,targetY)
                    return true
                }
                dragging=cellRects.indexOfFirst { it.contains(event.x,event.y) }
                if(dragging>=0) { dragX=event.x; dragY=event.y; invalidate(); return true }
            }
            MotionEvent.ACTION_MOVE -> if(dragging>=0) { dragX=event.x; dragY=event.y; invalidate(); return true }
            MotionEvent.ACTION_UP -> if(dragging>=0) {
                val idx=dragging
                val number=numbers[idx]
                val b=bitmap
                val tx=imageRect.left+targetX*imageRect.width()
                val ty=imageRect.top+targetY*imageRect.height()
                val correct= configured && number==secret && kotlin.math.hypot((event.x-tx).toDouble(),(event.y-ty).toDouble()) < min(imageRect.width(),imageRect.height())*.09
                dragging=-1
                if(correct) result(true) else { result(false); reshuffle() }
                invalidate(); return true
            }
        }
        return true
    }
}
