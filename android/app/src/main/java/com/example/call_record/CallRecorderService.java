package com.example.call_record;

import java.io.RandomAccessFile;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.AudioManager;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class CallRecorderService extends Service {
    private static final String CHANNEL_ID = "CallRecorderChannel";
    private AudioRecord recorder;
    private File outputFile;
    private Thread recordingThread;
    private boolean isRecording = false;
    private static final int SAMPLE_RATE = 44100; // Higher sample rate for better quality
    private static final int CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO;
    private static final int AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT;
    private static final float AUDIO_GAIN = 4.0f; // Increased gain for call recording
    private static final float MIN_AUDIO_THRESHOLD = 10.0f; // Lower threshold for call audio
    private String phoneNumber = "Unknown";
    private long callStartTime = 0;

    // NEW fields
    private int bufferSize = 0;
    private AudioManager audioManager = null;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d("CallRecorderService", "Service onCreate called");
        createNotificationChannel();
        Log.d("CallRecorderService", "Notification channel created");
        logAudioCapabilities();
    }

    private void logAudioCapabilities() {
        Log.d("CallRecorderService", "=== Device Audio Capabilities ===");
        Log.d("CallRecorderService", "Android Version: " + Build.VERSION.RELEASE);
        Log.d("CallRecorderService", "SDK Level: " + Build.VERSION.SDK_INT);
        Log.d("CallRecorderService", "Device: " + Build.MANUFACTURER + " " + Build.MODEL);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.ICE_CREAM_SANDWICH) {
            Log.d("CallRecorderService", "✅ VOICE_CALL supported by Android version");
        } else {
            Log.d("CallRecorderService", "❌ VOICE_CALL not supported by Android version");
        }
        Log.d("CallRecorderService", "=== End Audio Capabilities ===");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d("CallRecorderService", "onStartCommand called with startId: " + startId);
        try {
            // Extract call information from intent
            if (intent != null) {
                String pn = intent.getStringExtra("phoneNumber");
                long st = intent.getLongExtra("callStartTime", System.currentTimeMillis());
                if (pn != null) phoneNumber = pn;
                callStartTime = st;
            }

            startForeground(1, getNotification());
            Log.d("CallRecorderService", "Foreground service started successfully");

            // CALL THE CORRECT startRecording SIGNATURE
            startRecording(phoneNumber);

            Log.d("CallRecorderService", "Recording initialization completed");
        } catch (Exception e) {
            Log.e("CallRecorderService", "Error in onStartCommand", e);
        }
        return START_STICKY;
    }

    private void startRecording(String phoneNumber) {
        try {
            // Compute buffer size (guard for invalid values)
            bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT);
            if (bufferSize <= 0) {
                bufferSize = SAMPLE_RATE * 2; // fallback
            }

            // Audio source preference: try VOICE_COMMUNICATION first, fallback to MIC
            int audioSource = MediaRecorder.AudioSource.VOICE_COMMUNICATION;
            try {
                recorder = new AudioRecord(audioSource, SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT, bufferSize * 2);
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    recorder.release();
                    recorder = null;
                    throw new Exception("VOICE_COMMUNICATION not initialized");
                }
                Log.d("CallRecorderService", "Initialized AudioRecord with VOICE_COMMUNICATION");
            } catch (Exception e) {
                Log.w("CallRecorderService", "VOICE_COMMUNICATION not available or failed, falling back to MIC: " + e.getMessage());
                recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT, bufferSize * 2);
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    Log.e("CallRecorderService", "MIC source also failed to initialize (state=" + recorder.getState() + ")");
                    recorder.release();
                    recorder = null;
                    throw new Exception("Failed to initialize any AudioRecord source");
                } else {
                    Log.d("CallRecorderService", "Initialized AudioRecord with MIC");
                }
            }

            // File path inside app-specific external files dir
            File storageDir = new File(getExternalFilesDir(null), "SafeNest/Recordings");
            if (!storageDir.exists()) storageDir.mkdirs();

            outputFile = new File(storageDir, "call_" + phoneNumber.replaceAll("[^0-9A-Za-z]", "") + "_" + System.currentTimeMillis() + ".wav");

            // Speakerphone hack: try to force speaker on so mic captures both sides (may not work on all devices)
            audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audioManager != null) {
                try {
                    // Save previous state? We just set true; on stop we'll set false (best-effort)
                    audioManager.setSpeakerphoneOn(true);
                    Log.d("CallRecorderService", "Speakerphone forced ON for recording (may help capture both sides)");
                } catch (Exception e) {
                    Log.w("CallRecorderService", "Failed to set speakerphone on: " + e.getMessage());
                }
            }

            recorder.startRecording();
            isRecording = true;

            // Start recording thread that writes a proper WAV file (writes header + PCM data)
            recordingThread = new Thread(() -> {
                writeWavFile(outputFile, bufferSize);
            }, "AudioRecorder Thread");
            recordingThread.start();

            Log.d("CallRecorderService", "Recording started, saving at: " + outputFile.getAbsolutePath());

        } catch (Exception e) {
            Log.e("CallRecorderService", "startRecording failed", e);
            // ensure cleanup
            if (recorder != null) {
                try { recorder.release(); } catch (Exception ex) {}
                recorder = null;
            }
            isRecording = false;
        }
    }

    private void writeWavFile(File file, int bufferSize) {
        // This method writes WAV header then continuously writes PCM data from recorder
        try (FileOutputStream fos = new FileOutputStream(file);
             BufferedOutputStream bos = new BufferedOutputStream(fos);
             DataOutputStream dos = new DataOutputStream(bos)) {

            byte[] buffer = new byte[bufferSize];
            // Use channels = 1 (mono)
            writeWavHeader(dos, SAMPLE_RATE, 1, AUDIO_FORMAT);

            Log.d("CallRecorderService", "🎵 Starting audio capture and processing...");
            int totalBytesRead = 0;
            int silenceCount = 0;
            long startTime = System.currentTimeMillis();

            while (isRecording && recorder != null) {
                int read = recorder.read(buffer, 0, buffer.length);
                if (read > 0) {
                    totalBytesRead += read;
                    byte[] processedBuffer = new byte[read];
                    boolean hasAudio = false;

                    for (int i = 0; i < read; i += 2) {
                        if (i + 1 < read) {
                            short sample = (short) ((buffer[i + 1] << 8) | (buffer[i] & 0xFF));

                            if (Math.abs(sample) > MIN_AUDIO_THRESHOLD) {
                                hasAudio = true;
                            }

                            int processed = processAudioSample(sample);

                            processedBuffer[i] = (byte) (processed & 0xFF);
                            processedBuffer[i + 1] = (byte) ((processed >> 8) & 0xFF);
                        } else {
                            processedBuffer[i] = buffer[i];
                        }
                    }

                    if (!hasAudio) {
                        silenceCount++;
                    } else {
                        silenceCount = 0;
                    }

                    dos.write(processedBuffer, 0, read);

                    long currentTime = System.currentTimeMillis();
                    if (currentTime - startTime > 5000) {
                        Log.d("CallRecorderService", "🎵 Recording progress: " + (totalBytesRead / 1024) + "KB, Silence streak: " + silenceCount);
                        startTime = currentTime;
                    }
                } else if (read == AudioRecord.ERROR_INVALID_OPERATION) {
                    Log.e("CallRecorderService", "❌ AudioRecord ERROR_INVALID_OPERATION");
                    break;
                } else if (read == AudioRecord.ERROR_BAD_VALUE) {
                    Log.e("CallRecorderService", "❌ AudioRecord ERROR_BAD_VALUE");
                    break;
                }
            }

            Log.d("CallRecorderService", "🎵 Recording completed. Total bytes: " + totalBytesRead);
            updateWavHeader(file);
        } catch (IOException e) {
            Log.e("CallRecorderService", "❌ Failed to write WAV", e);
        }
    }

    private int processAudioSample(short sample) {
        int processed = sample;
        processed = (int) (processed * AUDIO_GAIN);
        if (processed > 32767) processed = 32767;
        else if (processed < -32768) processed = -32768;
        if (Math.abs(processed) < MIN_AUDIO_THRESHOLD) processed = 0;
        return processed;
    }

    private void stopRecording() {
        isRecording = false;
        try {
            if (recordingThread != null && recordingThread.isAlive()) recordingThread.join(1000);
            if (recorder != null && recorder.getState() == AudioRecord.STATE_INITIALIZED) recorder.stop();
        } catch (Exception e) {
            Log.e("CallRecorderService", "Error stopping recorder", e);
        } finally {
            try {
                if (recorder != null) recorder.release();
            } catch (Exception e) {}
            recorder = null;

            // Restore speakerphone state (best-effort)
            try {
                if (audioManager != null) {
                    audioManager.setSpeakerphoneOn(false);
                }
            } catch (Exception e) {
                Log.w("CallRecorderService", "Failed to restore speakerphone state: " + e.getMessage());
            }

            recordingThread = null;
            Log.d("CallRecorderService", "Recording stopped and cleaned up");

            // Upload to server automatically (if outputFile available)
            if (outputFile != null && outputFile.exists()) {
                uploadFileToServer(outputFile);
            }
        }
    }

    private void uploadFileToServer(File file) {
        new Thread(() -> {
            try {
                String serverUrl = "http://192.168.18.41:5000/upload"; // Flask server IP
                HttpURLConnection conn = (HttpURLConnection) new URL(serverUrl).openConnection();
                conn.setDoOutput(true);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/octet-stream");

                FileInputStream fis = new FileInputStream(file);
                OutputStream os = conn.getOutputStream();
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = fis.read(buffer)) != -1) {
                    os.write(buffer, 0, bytesRead);
                }
                os.flush();
                os.close();
                fis.close();

                int responseCode = conn.getResponseCode();
                Log.d("CallRecorderService", "Upload response code: " + responseCode);
                conn.disconnect();
            } catch (Exception e) {
                Log.e("CallRecorderService", "Failed to upload file", e);
            }
        }).start();
    }

    private Notification getNotification() {
        String title = "Call Recorder Active";
        String content = "Recording call from: " + phoneNumber;

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(content)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = "Call Recording";
            String description = "Channel for call recording service";
            int importance = NotificationManager.IMPORTANCE_LOW;
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, name, importance);
            channel.setDescription(description);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void writeWavHeader(DataOutputStream out, int sampleRate, int channels, int encoding) throws IOException {
        int bitsPerSample = (encoding == AudioFormat.ENCODING_PCM_16BIT) ? 16 : 8;
        int byteRate = sampleRate * channels * bitsPerSample / 8;

        out.writeBytes("RIFF");
        out.writeInt(0); // placeholder for file size
        out.writeBytes("WAVE");
        out.writeBytes("fmt ");
        out.writeInt(16); // PCM format
        out.writeShort((short) 1); // PCM
        out.writeShort((short) channels); // Channels (mono=1)
        out.writeInt(sampleRate);
        out.writeInt(byteRate);
        out.writeShort((short) (channels * bitsPerSample / 8));
        out.writeShort((short) bitsPerSample);
        out.writeBytes("data");
        out.writeInt(0); // placeholder for data size
    }

    private void updateWavHeader(File wavFile) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(wavFile, "rw");
        long fileLength = raf.length();
        raf.seek(4);
        raf.writeInt((int) (fileLength - 8));
        raf.seek(40);
        raf.writeInt((int) (fileLength - 44));
        raf.close();
    }

    @Override
    public void onDestroy() {
        stopRecording();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
