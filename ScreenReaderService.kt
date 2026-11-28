package com.example.voicequestionoverlay

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class ScreenReaderService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ScreenReaderService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun captureCurrentScreenText(): String? {
        val root = rootInActiveWindow ?: return null
        val texts = LinkedHashSet<String>()
        collectNodeTexts(root, texts)
        if (texts.isEmpty()) return null
        return texts.joinToString("\n")
    }

    private fun collectNodeTexts(node: AccessibilityNodeInfo?, out: LinkedHashSet<String>) {
        if (node == null) return

        val pkg = node.packageName?.toString()
        if (pkg == packageName) {
            return
        }

        val rawText = node.text?.toString()?.trim()
        val descText = node.contentDescription?.toString()?.trim()

        val candidate = when {
            !rawText.isNullOrBlank() -> rawText
            !descText.isNullOrBlank() -> descText
            else -> null
        }

        if (!candidate.isNullOrBlank() && candidate.length > 1) {
            out.add(candidate)
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            if (child != null) {
                collectNodeTexts(child, out)
                child.recycle()
            }
        }
    }
}
