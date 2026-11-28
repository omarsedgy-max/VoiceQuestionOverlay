package com.example.voicequestionoverlay

import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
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

    // ضع مفتاح Gemini API هنا قبل الحفظ
    private val geminiApiKey = "AQ.Ab8RN6JSif37m-mQ0YDh1f29oL3LlnPkw0EOsLedNPzSDdmgbA"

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
            layoutFlag
        ).apply {
            format = PixelFormat.TRANSLUCENT
            gravity = Gravity.BOTTOM
            y = 24
        }

        btnListen.setOnClickListener {
            startListening()
        }

        btnClose.setOnClickListener {
            stopSelf()
        }

        try {
            windowManager.addView(view, params)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun setupSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateAnswerText("التعرف على الصوت غير متاح على هذا الجهاز")
            return
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                updateAnswerText("جاري الاستماع... انطق السؤال")
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {}

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                updateAnswerText("جاري إرسال السؤال إلى Gemini...")
            }

            override fun onError(error: Int) {
                val msg = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "مشكلة في التقاط الصوت"
                    SpeechRecognizer.ERROR_CLIENT -> "خطأ في مشغل الصوت بالهاتف"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "يلزم منح صلاحية الميكروفون"
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "تحقق من اتصال الإنترنت"
                    SpeechRecognizer.ERROR_NO_MATCH -> "لم يتم التقاط كلام واضح، اضغط (اسمع)"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "التعرف الصوتي مشغول، حاول ثانية"
                    SpeechRecognizer.ERROR_SERVER -> "خطأ من خدمة التعرف الصوتي"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم يُسمع صوت، اضغط (اسمع)"
                    else -> "تعذر التعرف على الصوت (كود $error)"
                }
                updateAnswerText(msg)
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spokenText = matches?.firstOrNull()
                if (!spokenText.isNullOrBlank()) {
                    updateAnswerText("السؤال: $spokenText\nجاري جلب الإجابة...")
                    askGemini(spokenText)
                } else {
                    updateAnswerText("لم يظهر نص واضح، حاول مرة أخرى")
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                if (!partial.isNullOrBlank()) {
                    updateAnswerText("يُسمع الآن: $partial")
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            updateAnswerText("تعذر بدء الاستماع الآن")
        }
    }

    private fun askGemini(question: String) {
        if (geminiApiKey.isBlank() || geminiApiKey == "PUT_YOUR_GEMINI_API_KEY_HERE") {
            updateAnswerText("ضع مفتاح Gemini API أولاً")
            return
        }

        val prompt = """
            أنت مساعد سريع لأسئلة الاختيار من متعدد (MCQ).
            أجب بأقصى سرعة وإيجاز:
            - اكتب الخيار الصحيح وحرفه أولاً في سطر واحد مباشر.
            - أضف سطراً قصيراً جداً (حد أقصى 12 كلمة) يوضح السبب.
            السؤال:
            $question
        """.trimIndent()

        val jsonBody = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", prompt))
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
                put("maxOutputTokens", 120)
            })
        }

        val requestBody = jsonBody.toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val url =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$geminiApiKey"

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                updateAnswerText("فشل الاتصال بـ Gemini: ${e.localizedMessage ?: "خطأ شبكة"}")
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    val rawBody = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        updateAnswerText("رد Gemini خطأ (${res.code})")
                        return
                    }

                    val answerText = extractGeminiAnswer(rawBody)
                    updateAnswerText(answerText.ifBlank { "لم تصل إجابة نصية" })
                }
            }
        })
    }

    private fun extractGeminiAnswer(rawJson: String): String {
        return try {
            val root = JSONObject(rawJson)
            val candidates = root.optJSONArray("candidates") ?: return ""
            val firstCandidate = candidates.optJSONObject(0) ?: return ""
            val content = firstCandidate.optJSONObject("content") ?: return ""
            val parts = content.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val text = parts.optJSONObject(i)?.optString("text").orEmpty()
                if (text.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(text.trim())
                }
            }
            sb.toString()
        } catch (_: Exception) {
            ""
        }
    }

    private fun updateAnswerText(text: String) {
        mainHandler.post {
            tvAnswer?.text = text
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        overlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        overlayView = null
        tvAnswer = null
        super.onDestroy()
    }
}

