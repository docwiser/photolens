package com.photolens.services

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.photolens.R
import com.photolens.ui.PhotoLensAccessibilityActivity
import java.io.File
import java.io.FileOutputStream

class PhotoLensAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val rootNode = rootInActiveWindow ?: return
        addActionsToImages(rootNode)
        rootNode.recycle()

        // Detect when the custom accessibility actions are selected
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val source = event.source ?: return
            if (event.action == R.id.action_describe_with_photolens || 
                event.action == R.id.action_ocr_with_photolens) {
                val isOcr = event.action == R.id.action_ocr_with_photolens
                captureAndAnalyzeNode(source, isOcr)
            }
            source.recycle()
        }
    }

    private fun addActionsToImages(node: AccessibilityNodeInfo?) {
        if (node == null) return

        val compatNode = androidx.core.view.accessibility.AccessibilityNodeInfoCompat.wrap(node)
        val isImage = compatNode.className?.toString()?.contains("ImageView") == true ||
                compatNode.roleDescription?.toString()?.contains("image", ignoreCase = true) == true

        if (isImage) {
            
            // Add custom actions to the view's representation
            val describeAction = AccessibilityNodeInfo.AccessibilityAction(
                R.id.action_describe_with_photolens,
                "Describe with PhotoLens"
            )
            val ocrAction = AccessibilityNodeInfo.AccessibilityAction(
                R.id.action_ocr_with_photolens,
                "Perform OCR with PhotoLens"
            )
            
            node.addAction(describeAction)
            node.addAction(ocrAction)

            // Append helper instructions to the node's hint text
            val originalHint = node.hintText?.toString() ?: ""
            val customHint = "Actions available: Swipe up then right to Describe with PhotoLens or Perform OCR with PhotoLens."
            if (!originalHint.contains("PhotoLens")) {
                node.hintText = if (originalHint.isNotEmpty()) "$originalHint. $customHint" else customHint
            }
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            addActionsToImages(child)
            child?.recycle()
        }
    }

    private fun captureAndAnalyzeNode(node: AccessibilityNodeInfo, isOcr: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "PhotoLens overlay feature requires Android 11 (API 30) or above.", Toast.LENGTH_LONG).show()
            return
        }

        val rect = Rect()
        node.getBoundsInScreen(rect)

        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshotResult: ScreenshotResult) {
                    val hardwareBuffer = screenshotResult.hardwareBuffer
                    val colorSpace = screenshotResult.colorSpace
                    val fullBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
                    
                    if (fullBitmap != null) {
                        // Clamp coordinates to prevent out of bounds crashes
                        val left = rect.left.coerceIn(0, fullBitmap.width)
                        val top = rect.top.coerceIn(0, fullBitmap.height)
                        val right = rect.right.coerceIn(left, fullBitmap.width)
                        val bottom = rect.bottom.coerceIn(top, fullBitmap.height)
                        val width = right - left
                        val height = bottom - top

                        if (width > 0 && height > 0) {
                            val cropped = Bitmap.createBitmap(fullBitmap, left, top, width, height)
                            
                            // Save cropped bitmap to temp file in cache
                            val tempFile = File(cacheDir, "temp_screenshot.jpg")
                            try {
                                FileOutputStream(tempFile).use { out ->
                                    cropped.compress(Bitmap.CompressFormat.JPEG, 95, out)
                                }
                                
                                // Launch the bottom sheet Activity
                                val intent = Intent(this@PhotoLensAccessibilityService, PhotoLensAccessibilityActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    putExtra("image_path", tempFile.absolutePath)
                                    putExtra("is_ocr", isOcr)
                                }
                                startActivity(intent)
                            } catch (e: Exception) {
                                e.printStackTrace()
                                Toast.makeText(this@PhotoLensAccessibilityService, "Error processing screenshot", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    hardwareBuffer.close()
                }

                override fun onFailure(errorCode: Int) {
                    Toast.makeText(this@PhotoLensAccessibilityService, "Failed to capture screen image", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    override fun onInterrupt() {}
}
