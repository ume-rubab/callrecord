package com.example.call_record

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import android.content.SharedPreferences
import android.content.Context
import android.media.MediaPlayer
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : FlutterActivity() {
    private val CHANNEL = "com.example.call_record/call_info"
    private var mediaPlayer: MediaPlayer? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL).setMethodCallHandler { call, result ->
            when (call.method) {
                "getCallInfo" -> {
                    val callInfo = getCallInfo()
                    result.success(callInfo)
                }
                "getRecordingsList" -> {
                    val recordingsList = getRecordingsList()
                    result.success(recordingsList)
                }
                "getAudioDuration" -> {
                    val filePath = call.argument<String>("filePath")
                    if (filePath != null) {
                        val duration = getAudioDuration(filePath)
                        result.success(duration)
                    } else {
                        result.error("INVALID_ARGUMENT", "File path is required", null)
                    }
                }
                "playAudio" -> {
                    val filePath = call.argument<String>("filePath")
                    if (filePath != null) {
                        playAudio(filePath)
                        result.success("Playing")
                    } else {
                        result.error("INVALID_ARGUMENT", "File path is required", null)
                    }
                }
                "stopAudio" -> {
                    stopAudio()
                    result.success("Stopped")
                }
                "testRecording" -> {
                    val testResult = testRecording()
                    result.success(testResult)
                }
                else -> {
                    result.notImplemented()
                }
            }
        }
    }

    private fun getCallInfo(): String {
        try {
            val prefs: SharedPreferences = getSharedPreferences("call_info", Context.MODE_PRIVATE)
            val phoneNumber = prefs.getString("lastCallNumber", "No calls yet") ?: "No calls yet"
            val callTime = prefs.getString("lastCallTime", "No calls yet") ?: "No calls yet"
            val callStatus = prefs.getString("lastCallStatus", "IDLE") ?: "IDLE"
            val callDuration = prefs.getLong("lastCallDuration", 0)
            
            val durationText = if (callDuration > 0) {
                val minutes = callDuration / (1000 * 60)
                val seconds = (callDuration % (1000 * 60)) / 1000
                "${minutes}m ${seconds}s"
            } else {
                "No calls yet"
            }
            
            return "$phoneNumber|$callTime|$callStatus|$durationText"
        } catch (e: Exception) {
            return "No calls yet|No calls yet|IDLE|No calls yet"
        }
    }

    private fun getRecordingsList(): String {
        try {
            // Fix: Use the same directory where CallRecorderService saves recordings
            val recordingsDir = File(getExternalFilesDir(null), "SafeNest/Recordings")
            if (!recordingsDir.exists() || !recordingsDir.isDirectory) {
                return ""
            }

            val files = recordingsDir.listFiles { file ->
                file.isFile && (file.name.endsWith(".wav") || file.name.endsWith(".mp3"))
            }

            if (files.isNullOrEmpty()) {
                return ""
            }

            val recordingsList = mutableListOf<String>()
            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

            for (file in files.sortedByDescending { it.lastModified() }) {
                val fileName = file.name
                val filePath = file.absolutePath
                val fileSize = formatFileSize(file.length())
                val lastModified = sdf.format(Date(file.lastModified()))

                // Extract phone number from filename (format: call_03028946183_20250915_111802.wav)
                val phoneNumber = extractPhoneNumberFromFileName(fileName)
                
                // Get audio duration
                val duration = getAudioDuration(filePath)

                recordingsList.add("$fileName|$filePath|$fileSize|$phoneNumber|$lastModified|$duration")
            }

            return recordingsList.joinToString("|||")
        } catch (e: Exception) {
            return ""
        }
    }

    private fun formatFileSize(bytes: Long): String {
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0

        return when {
            gb >= 1 -> String.format("%.1f GB", gb)
            mb >= 1 -> String.format("%.1f MB", mb)
            kb >= 1 -> String.format("%.1f KB", kb)
            else -> "$bytes B"
        }
    }

    private fun extractPhoneNumberFromFileName(fileName: String): String {
        try {
            // Extract phone number from filename like: call_03028946183_20250915_111802.wav
            val parts = fileName.split("_")
            if (parts.size >= 2) {
                return parts[1]
            }
        } catch (e: Exception) {
            // Ignore
        }
        return "Unknown"
    }

    private fun playAudio(filePath: String) {
        try {
            stopAudio() // Stop any currently playing audio
            
            mediaPlayer = MediaPlayer().apply {
                setDataSource(filePath)
                
                // Set volume before preparing
                setVolume(1.0f, 1.0f) // Max volume
                
                setOnPreparedListener { player ->
                    android.util.Log.d("MainActivity", "Audio prepared, starting playback")
                    player.start()
                }
                
                setOnCompletionListener {
                    android.util.Log.d("MainActivity", "Audio playback completed")
                    stopAudio()
                }
                
                setOnErrorListener { _, what, extra ->
                    android.util.Log.e("MainActivity", "MediaPlayer error: what=$what, extra=$extra")
                    stopAudio()
                    true
                }
                
                // Prepare asynchronously to avoid state issues
                prepareAsync()
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error playing audio: ${e.message}")
        }
    }

    private fun stopAudio() {
        try {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
            mediaPlayer = null
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error stopping audio: ${e.message}")
        }
    }

    private fun getAudioDuration(filePath: String): Int {
        return try {
            val mediaPlayer = MediaPlayer()
            mediaPlayer.setDataSource(filePath)
            mediaPlayer.prepare()
            val durationMs = mediaPlayer.duration
            val durationSeconds = if (durationMs > 0) durationMs / 1000 else 0
            android.util.Log.d("MainActivity", "Audio duration: ${durationSeconds}s for file: $filePath")
            mediaPlayer.release()
            
            // If MediaPlayer returns 0 or invalid duration, calculate from WAV file header
            if (durationSeconds <= 0) {
                val calculatedDuration = calculateWavDuration(filePath)
                android.util.Log.d("MainActivity", "Calculated WAV duration: ${calculatedDuration}s")
                calculatedDuration
            } else {
                durationSeconds
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error getting duration: ${e.message}")
            // Calculate duration from WAV file header
            val calculatedDuration = calculateWavDuration(filePath)
            android.util.Log.d("MainActivity", "Fallback calculated duration: ${calculatedDuration}s")
            calculatedDuration
        }
    }
    
    private fun calculateWavDuration(filePath: String): Int {
        return try {
            val file = File(filePath)
            if (!file.exists()) return 0
            
            val fileSize = file.length()
            // WAV file calculation: (file_size - 44) / (sample_rate * channels * bits_per_sample / 8)
            // For our format: 44100 Hz, 1 channel, 16 bits per sample
            val sampleRate = 44100
            val channels = 1
            val bitsPerSample = 16
            val bytesPerSecond = sampleRate * channels * bitsPerSample / 8
            
            val audioDataSize = fileSize - 44 // Subtract WAV header size
            val durationSeconds = (audioDataSize / bytesPerSecond).toInt()
            
            android.util.Log.d("MainActivity", "WAV calculation: fileSize=${fileSize}, audioDataSize=${audioDataSize}, bytesPerSecond=${bytesPerSecond}, duration=${durationSeconds}s")
            
            maxOf(durationSeconds, 1) // At least 1 second
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error calculating WAV duration: ${e.message}")
            1
        }
    }

    private fun testRecording(): String {
        return try {
            android.util.Log.d("MainActivity", "Testing recording capabilities...")
            
            // Test audio source availability
            val audioSources = listOf(
                android.media.MediaRecorder.AudioSource.VOICE_CALL,
                android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION,
                android.media.MediaRecorder.AudioSource.MIC,
                android.media.MediaRecorder.AudioSource.CAMCORDER,
                android.media.MediaRecorder.AudioSource.DEFAULT
            )
            
            val sourceNames = listOf("VOICE_CALL", "VOICE_COMMUNICATION", "VOICE_RECOGNITION", "MIC", "CAMCORDER", "DEFAULT")
            val availableSources = mutableListOf<String>()
            
            for (i in audioSources.indices) {
                try {
                    val bufferSize = android.media.AudioRecord.getMinBufferSize(
                        44100,
                        android.media.AudioFormat.CHANNEL_IN_MONO,
                        android.media.AudioFormat.ENCODING_PCM_16BIT
                    )
                    
                    val recorder = android.media.AudioRecord(
                        audioSources[i],
                        44100,
                        android.media.AudioFormat.CHANNEL_IN_MONO,
                        android.media.AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize * 2
                    )
                    
                    if (recorder.state == android.media.AudioRecord.STATE_INITIALIZED) {
                        availableSources.add("✅ ${sourceNames[i]}")
                        recorder.release()
                    } else {
                        availableSources.add("❌ ${sourceNames[i]} (State: ${recorder.state})")
                        recorder.release()
                    }
                } catch (e: SecurityException) {
                    availableSources.add("❌ ${sourceNames[i]} (Security: ${e.message})")
                } catch (e: Exception) {
                    availableSources.add("❌ ${sourceNames[i]} (Error: ${e.message})")
                }
            }
            
            val result = "Audio Sources Test:\n${availableSources.joinToString("\n")}\n\n" +
                    "Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n" +
                    "Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})"
            
            android.util.Log.d("MainActivity", "Recording test completed")
            result
            
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error in test recording: ${e.message}")
            "Error testing recording: ${e.message}"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopAudio()
    }
}
