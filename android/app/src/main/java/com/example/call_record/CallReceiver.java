
package com.example.call_record;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class CallReceiver extends BroadcastReceiver {
    private static boolean isRecording = false;
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static String currentPhoneNumber = "";
    private static long callStartTime = 0;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;

        String action = intent.getAction();
        Log.d("CallReceiver", "Received action: " + action);

        if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(action)) {
            String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
            String phoneNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER);

            Log.d("CallReceiver", "📞 Phone state: " + state + ", Number: " + phoneNumber);

            // Handle incoming call ringing - DON'T start recording yet
            if (TelephonyManager.EXTRA_STATE_RINGING.equals(state)) {
                Log.d("CallReceiver", "📞 Incoming call ringing from: " + phoneNumber);
                currentPhoneNumber = phoneNumber != null ? phoneNumber : "Unknown";
                // DON'T set callStartTime here - only when actually answered
                
                // Save call info for UI display (but don't start recording)
                saveCallInfo(context, currentPhoneNumber, System.currentTimeMillis(), "RINGING");
            }
            // Start recording ONLY when call is actually answered/attended
            else if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state) && !isRecording) {
                Log.d("CallReceiver", "📞 Call answered/attended - Starting recording service NOW");
                isRecording = true;
                callStartTime = System.currentTimeMillis(); // Start timing only when answered

                // Save call info
                saveCallInfo(context, currentPhoneNumber, callStartTime, "ACTIVE");

                Intent serviceIntent = new Intent(context, CallRecorderService.class);
                serviceIntent.putExtra("phoneNumber", currentPhoneNumber);
                serviceIntent.putExtra("callStartTime", callStartTime);
                
                // Acquire wake lock to prevent app termination
                PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                PowerManager.WakeLock wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CallRecorder::WakeLock");
                wakeLock.acquire(10*60*1000L /*10 minutes*/);
                
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        context.startForegroundService(serviceIntent);
                        Log.d("CallReceiver", "✅ Recording started - Call answered successfully");
                    } else {
                        context.startService(serviceIntent);
                        Log.d("CallReceiver", "✅ Recording started - Call answered successfully");
                    }
                } catch (Exception e) {
                    Log.e("CallReceiver", "❌ Failed to start recording service: " + e.getMessage());
                    isRecording = false;
                }
            }
            // Stop recording when call ends
            else if (TelephonyManager.EXTRA_STATE_IDLE.equals(state) && isRecording) {
                Log.d("CallReceiver", "📞 Call ended - Stopping recording service");
                isRecording = false;

                // Calculate call duration
                long callDuration = System.currentTimeMillis() - callStartTime;
                saveCallInfo(context, currentPhoneNumber, callStartTime, "ENDED", callDuration);

                Intent serviceIntent = new Intent(context, CallRecorderService.class);

                // Give service a moment to finalize recording before stop
                handler.postDelayed(() -> {
                    try {
                        context.stopService(serviceIntent);
                        Log.d("CallReceiver", "✅ Recording service stopped safely");

                        // Send broadcast to Flutter for transcription
                        Log.d("CallReceiver", "📤 Triggering transcription broadcast");
                        Intent transcribeIntent = new Intent("com.example.call_record.TRANSCRIBE");
                        transcribeIntent.putExtra("phoneNumber", currentPhoneNumber);
                        transcribeIntent.putExtra("callDuration", callDuration);
                        context.sendBroadcast(transcribeIntent);

                    } catch (Exception e) {
                        Log.e("CallReceiver", "❌ Error stopping service: " + e.getMessage());
                    }
                }, 2000); // 2s delay for cleanup
            }
            // Handle outgoing calls (when user makes a call) - Start recording when call connects
            else if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state) && !isRecording && currentPhoneNumber.isEmpty()) {
                Log.d("CallReceiver", "📞 Outgoing call connected - Starting recording service");
                isRecording = true;
                callStartTime = System.currentTimeMillis(); // Start timing when call connects
                currentPhoneNumber = "Outgoing Call";

                // Save call info
                saveCallInfo(context, currentPhoneNumber, callStartTime, "ACTIVE");

                Intent serviceIntent = new Intent(context, CallRecorderService.class);
                serviceIntent.putExtra("phoneNumber", currentPhoneNumber);
                serviceIntent.putExtra("callStartTime", callStartTime);
                
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        context.startForegroundService(serviceIntent);
                        Log.d("CallReceiver", "✅ Outgoing call recording started - Call connected");
                    } else {
                        context.startService(serviceIntent);
                        Log.d("CallReceiver", "✅ Outgoing call recording started - Call connected");
                    }
                } catch (Exception e) {
                    Log.e("CallReceiver", "❌ Failed to start outgoing call recording: " + e.getMessage());
                    isRecording = false;
                }
            }
        }
        else if ("android.intent.action.BOOT_COMPLETED".equals(action)) {
            Log.d("CallReceiver", "Boot completed - CallReceiver active");
            // Reset state on boot
            isRecording = false;
            currentPhoneNumber = "";
            callStartTime = 0;
        }
    }

    private void saveCallInfo(Context context, String phoneNumber, long startTime, String status) {
        saveCallInfo(context, phoneNumber, startTime, status, 0);
    }

    private void saveCallInfo(Context context, String phoneNumber, long startTime, String status, long duration) {
        try {
            SharedPreferences prefs = context.getSharedPreferences("call_info", Context.MODE_PRIVATE);
            SharedPreferences.Editor editor = prefs.edit();
            
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
            String formattedTime = sdf.format(new Date(startTime));
            
            editor.putString("lastCallNumber", phoneNumber);
            editor.putString("lastCallTime", formattedTime);
            editor.putString("lastCallStatus", status);
            editor.putLong("lastCallDuration", duration);
            editor.putLong("lastCallStartTime", startTime);
            editor.apply();
            
            Log.d("CallReceiver", "Call info saved: " + phoneNumber + " at " + formattedTime + " - " + status);
        } catch (Exception e) {
            Log.e("CallReceiver", "Error saving call info: " + e.getMessage());
        }
    }
}
