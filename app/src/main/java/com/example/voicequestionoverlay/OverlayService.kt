package com.example.voicequestionoverlay

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private var tvAnswer: TextView? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private val httpClient = OkHttpClient()
    private val mainHandler = Handler(Looper.getMainLooper())

    // ضع مفتاح Gemini API هنا أو مرره أثناء البناء
    private val geminiApiKey = "PUT_YOUR_GEMINI_API_KEY_HERE"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showOverlayBar()
        setupSpeechRecognizer()
    }

    private fun showOverlayBar() {
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_bar, null)
        overlayView = view

        tvAnswer = view.findViewById(R.id.tvAnswer)
        val btnListen = view.findViewById<Button>(R.id.btnListen)
        val btnClose = view.findViewById<Button>(R.id.btnClose)

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM
            y = 24
        }

        btnListen.setOnClickListener {
            startListening()
        }

        btnClose.setOnClickListener {
            stopSelf()
        }

        windowManager.addView(view, params)
    }

    private fun setupSpeechRecognizer() {
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) {
                    updateAnswerText("جاري الاستماع... تحدث الآن")
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    updateAnswerText("جاري تحليل السؤال عبر Gemini...")
                }

                override fun onError(error: Int) {
                    updateAnswerText("لم يتضح الصوت، اضغط (اسمع) للمحاولة مرة أخرى")
                }

                override fun onResults(results: android.os.Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spokenText = matches?.firstOrNull()
                    if (!spokenText.isNullOrBlank()) {
                        updateAnswerText("السؤال: $spokenText\nجاري جلب الإجابة...")
                        askGemini(spokenText)
                    } else {
                        updateAnswerText("لم يتم التقاط نص واضح")
                    }
                }

                override fun onPartialResults(partialResults: android.os.Bundle?) {}
                override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
            })
        } else {
            updateAnswerText("خدمة التعرف على الصوت غير متاحة على الجهاز")
        }
    }

    private fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        mainHandler.post {
            speechRecognizer?.startListening(intent)
        }
    }

    private fun askGemini(questionText: String) {
        if (geminiApiKey == "PUT_YOUR_GEMINI_API_KEY_HERE" || geminiApiKey.isBlank()) {
            updateAnswerText("يرجى إضافة مفتاح Gemini API أولاً")
            return
        }

        val prompt = """
            أنت مساعد سريع ودقيق للإجابة على الأسئلة.
            إذا كان السؤال اختيار من متعدد (MCQ):
            - ابدأ مباشرة بالاختيار الصحيح ونصه بوضوح.
            - ثم أضف سبباً واحداً مختصراً جداً (سطر واحد فقط).
            إذا لم يكن اختيار من متعدد:
            - أعطِ إجابة مباشرة ودقيقة ومختصرة.

            السؤال:
            $questionText
        """.trimIndent()

        val partsArray = JSONArray().put(
            JSONObject().put("text", prompt)
        )
        val contentObj = JSONObject().put("parts", partsArray)
        val bodyJson = JSONObject().put("contents", JSONArray().put(contentObj))

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$geminiApiKey"
        val requestBody = bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                updateAnswerText("تعذر الاتصال بـ Gemini: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                val rawBody = response.body?.string()
                if (!response.isSuccessful || rawBody.isNullOrBlank()) {
                    updateAnswerText("خطأ من Gemini (${response.code})")
                    return
                }
                try {
                    val json = JSONObject(rawBody)
                    val candidates = json.optJSONArray("candidates")
                    val firstCandidate = candidates?.optJSONObject(0)
                    val content = firstCandidate?.optJSONObject("content")
                    val parts = content?.optJSONArray("parts")
                    val answer = parts?.optJSONObject(0)?.optString("text")?.trim()

                    if (!answer.isNullOrBlank()) {
                        updateAnswerText(answer)
                    } else {
                        updateAnswerText("لم ترد إجابة واضحة من Gemini")
                    }
                } catch (ex: Exception) {
                    updateAnswerText("تعذر قراءة رد Gemini")
                }
            }
        })
    }

    private fun updateAnswerText(text: String) {
        mainHandler.post {
            tvAnswer?.text = text
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        overlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
    }
}
