import 'package:flutter/material.dart';
import 'package:permission_handler/permission_handler.dart';
import 'package:flutter/services.dart';
import 'dart:async';

void main() {
  runApp(const MyApp());
}

class MyApp extends StatelessWidget {
  const MyApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      debugShowCheckedModeBanner: false,
      title: 'Call Recorder',
      theme: ThemeData(primarySwatch: Colors.blue),
      home: const HomePage(),
    );
  }
}

class HomePage extends StatefulWidget {
  const HomePage({super.key});

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends State<HomePage> {
  String status = "Checking permissions...";
  String lastCallNumber = "No calls yet";
  String lastCallTime = "No calls yet";
  String lastCallDuration = "No calls yet";
  String lastCallStatus = "IDLE";
  Timer? _timer;
  static const platform = MethodChannel('com.example.call_record/call_info');

  @override
  void initState() {
    super.initState();
    _requestPermissions();
    _startListeningForCallUpdates();
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  void _startListeningForCallUpdates() {
    _timer = Timer.periodic(const Duration(seconds: 2), (timer) {
      _updateCallInfo();
    });
  }

  Future<void> _updateCallInfo() async {
    try {
      final String result = await platform.invokeMethod('getCallInfo');
      if (result.isNotEmpty) {
        final parts = result.split('|');
        if (parts.length >= 4) {
          setState(() {
            lastCallNumber = parts[0];
            lastCallTime = parts[1];
            lastCallStatus = parts[2];
            lastCallDuration = parts[3];
          });
        }
      }
    } catch (e) {
      // Handle error silently
    }
  }

  Future<void> _requestPermissions() async {
    Map<Permission, PermissionStatus> statuses = await [
      Permission.microphone,
      Permission.phone,
    ].request();

    if (await Permission.storage.isDenied) {
      await Permission.storage.request();
    }

    if (await Permission.notification.isDenied) {
      await Permission.notification.request();
    }

    bool essentialGranted =
        statuses[Permission.microphone]?.isGranted == true &&
        statuses[Permission.phone]?.isGranted == true;

    if (essentialGranted) {
      setState(() => status = "✅ Ready for Call Recording");
    } else {
      List<String> missingPermissions = [];
      if (statuses[Permission.microphone]?.isDenied == true) {
        missingPermissions.add("Microphone");
      }
      if (statuses[Permission.phone]?.isDenied == true) {
        missingPermissions.add("Phone");
      }

      setState(
        () =>
            status = "❌ Missing permissions: ${missingPermissions.join(', ')}",
      );
    }
  }

  Future<void> _debugPermissions() async {
    Map<Permission, PermissionStatus> allPermissions = {
      Permission.microphone: await Permission.microphone.status,
      Permission.phone: await Permission.phone.status,
      Permission.storage: await Permission.storage.status,
      Permission.notification: await Permission.notification.status,
    };

    String debugInfo = "Permission Status:\n";
    allPermissions.forEach((permission, status) {
      debugInfo +=
          "${permission.toString().split('.').last}: ${status.toString().split('.').last}\n";
    });

    showDialog(
      context: context,
      builder: (BuildContext context) {
        return AlertDialog(
          title: const Text("Permission Debug Info"),
          content: Text(debugInfo),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).pop(),
              child: const Text("Close"),
            ),
          ],
        );
      },
    );
  }

  Future<void> _testRecording() async {
    try {
      final String result = await platform.invokeMethod('testRecording');

      showDialog(
        context: context,
        builder: (BuildContext context) {
          return AlertDialog(
            title: const Text("Test Recording"),
            content: Text("Recording test result: $result"),
            actions: [
              TextButton(
                onPressed: () => Navigator.of(context).pop(),
                child: const Text("Close"),
              ),
            ],
          );
        },
      );
    } catch (e) {
      showDialog(
        context: context,
        builder: (BuildContext context) {
          return AlertDialog(
            title: const Text("Test Recording Error"),
            content: Text("Error: ${e.toString()}"),
            actions: [
              TextButton(
                onPressed: () => Navigator.of(context).pop(),
                child: const Text("Close"),
              ),
            ],
          );
        },
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text("Call Recorder"),
        backgroundColor: Colors.blue,
        foregroundColor: Colors.white,
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(16.0),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Card(
              elevation: 4,
              child: Padding(
                padding: const EdgeInsets.all(16.0),
                child: Column(
                  children: [
                    const Icon(
                      Icons.phone_callback,
                      size: 48,
                      color: Colors.blue,
                    ),
                    const SizedBox(height: 16),
                    Text(
                      status,
                      textAlign: TextAlign.center,
                      style: const TextStyle(
                        fontSize: 18,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text(
                      "App will automatically record calls",
                      textAlign: TextAlign.center,
                      style: TextStyle(fontSize: 14, color: Colors.grey[600]),
                    ),
                  ],
                ),
              ),
            ),

            const SizedBox(height: 20),

            Card(
              elevation: 4,
              child: Padding(
                padding: const EdgeInsets.all(16.0),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    const Text(
                      "Last Call Information",
                      style: TextStyle(
                        fontSize: 20,
                        fontWeight: FontWeight.bold,
                        color: Colors.blue,
                      ),
                    ),
                    const SizedBox(height: 16),

                    _buildInfoRow(
                      Icons.phone,
                      "Caller Number:",
                      lastCallNumber,
                    ),
                    const SizedBox(height: 12),
                    _buildInfoRow(
                      Icons.access_time,
                      "Call Time:",
                      lastCallTime,
                    ),
                    const SizedBox(height: 12),
                    _buildInfoRow(Icons.timer, "Duration:", lastCallDuration),
                    const SizedBox(height: 12),
                    _buildInfoRow(Icons.info, "Status:", lastCallStatus),
                  ],
                ),
              ),
            ),

            const SizedBox(height: 20),

            ElevatedButton.icon(
              onPressed: _updateCallInfo,
              icon: const Icon(Icons.refresh),
              label: const Text("Refresh Call Info"),
              style: ElevatedButton.styleFrom(
                padding: const EdgeInsets.symmetric(vertical: 12),
                backgroundColor: Colors.blue,
                foregroundColor: Colors.white,
              ),
            ),

            const SizedBox(height: 10),

            ElevatedButton.icon(
              onPressed: () async {
                await openAppSettings();
              },
              icon: const Icon(Icons.settings),
              label: const Text("Open App Settings"),
              style: ElevatedButton.styleFrom(
                padding: const EdgeInsets.symmetric(vertical: 12),
                backgroundColor: Colors.grey[600],
                foregroundColor: Colors.white,
              ),
            ),

            const SizedBox(height: 10),

            ElevatedButton.icon(
              onPressed: _debugPermissions,
              icon: const Icon(Icons.bug_report),
              label: const Text("Debug Permissions"),
              style: ElevatedButton.styleFrom(
                padding: const EdgeInsets.symmetric(vertical: 12),
                backgroundColor: Colors.orange,
                foregroundColor: Colors.white,
              ),
            ),

            const SizedBox(height: 10),

            ElevatedButton.icon(
              onPressed: _testRecording,
              icon: const Icon(Icons.mic),
              label: const Text("Test Recording"),
              style: ElevatedButton.styleFrom(
                padding: const EdgeInsets.symmetric(vertical: 12),
                backgroundColor: Colors.purple,
                foregroundColor: Colors.white,
              ),
            ),

            const SizedBox(height: 10),

            ElevatedButton.icon(
              onPressed: () {
                Navigator.push(
                  context,
                  MaterialPageRoute(
                    builder: (context) => const RecordingsListPage(),
                  ),
                );
              },
              icon: const Icon(Icons.list),
              label: const Text("View Recordings"),
              style: ElevatedButton.styleFrom(
                padding: const EdgeInsets.symmetric(vertical: 12),
                backgroundColor: Colors.green,
                foregroundColor: Colors.white,
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildInfoRow(IconData icon, String label, String value) {
    return Row(
      children: [
        Icon(icon, size: 20, color: Colors.blue),
        const SizedBox(width: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(
                label,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w500,
                  color: Colors.grey,
                ),
              ),
              Text(
                value,
                style: const TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.bold,
                ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}

class RecordingsListPage extends StatefulWidget {
  const RecordingsListPage({super.key});

  @override
  State<RecordingsListPage> createState() => _RecordingsListPageState();
}

class _RecordingsListPageState extends State<RecordingsListPage> {
  List<RecordingFile> recordings = [];
  bool isLoading = true;
  String? currentlyPlaying;
  Duration? audioDuration;
  Duration currentPosition = Duration.zero;
  Timer? positionTimer;
  static const platform = MethodChannel('com.example.call_record/call_info');

  @override
  void initState() {
    super.initState();
    _loadRecordings();
  }

  @override
  void dispose() {
    positionTimer?.cancel();
    super.dispose();
  }

  Future<void> _loadRecordings() async {
    setState(() => isLoading = true);
    try {
      final String result = await platform.invokeMethod('getRecordingsList');
      if (result.isNotEmpty) {
        List<RecordingFile> loadedRecordings = [];
        List<String> files = result.split('|||');

        for (String fileInfo in files) {
          if (fileInfo.isNotEmpty) {
            List<String> parts = fileInfo.split('|');
            if (parts.length >= 6) {
              loadedRecordings.add(
                RecordingFile(
                  fileName: parts[0],
                  filePath: parts[1],
                  fileSize: parts[2],
                  phoneNumber: parts[3],
                  timestamp: parts[4],
                  duration: int.tryParse(parts[5]) ?? 0, // ✅ added duration
                ),
              );
            }
          }
        }

        setState(() {
          recordings = loadedRecordings;
          isLoading = false;
        });
      } else {
        setState(() {
          recordings = [];
          isLoading = false;
        });
      }
    } catch (e) {
      setState(() {
        recordings = [];
        isLoading = false;
      });
    }
  }

  Future<void> _playRecording(RecordingFile recording) async {
    try {
      if (currentlyPlaying == recording.filePath) {
        await platform.invokeMethod('stopAudio');
        setState(() {
          currentlyPlaying = null;
          currentPosition = Duration.zero;
        });
        positionTimer?.cancel();
      } else {
        await platform.invokeMethod('stopAudio');
        positionTimer?.cancel();

        // Play audio using native method
        await platform.invokeMethod('playAudio', {
          'filePath': recording.filePath,
        });

        setState(() {
          currentlyPlaying = recording.filePath;
          currentPosition = Duration.zero;
          audioDuration = Duration(
            seconds: recording.duration > 0 ? recording.duration : 15,
          );
        });

        _startPositionTracking();
      }
    } catch (e) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('Error playing recording: ${e.toString()}'),
          backgroundColor: Colors.red,
          duration: const Duration(seconds: 3),
        ),
      );
    }
  }

  void _startPositionTracking() {
    positionTimer = Timer.periodic(const Duration(milliseconds: 100), (timer) {
      if (currentlyPlaying != null) {
        setState(() {
          currentPosition += const Duration(milliseconds: 100);
        });

        if (audioDuration != null && currentPosition >= audioDuration!) {
          _stopAudio();
        }
      } else {
        timer.cancel();
      }
    });
  }

  Future<void> _stopAudio() async {
    try {
      await platform.invokeMethod('stopAudio');
      setState(() {
        currentlyPlaying = null;
        currentPosition = Duration.zero;
      });
      positionTimer?.cancel();
    } catch (e) {}
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text("Call Recordings"),
        backgroundColor: Colors.green,
        foregroundColor: Colors.white,
      ),
      body: isLoading
          ? const Center(child: CircularProgressIndicator())
          : recordings.isEmpty
          ? const Center(
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Icon(Icons.mic_off, size: 64, color: Colors.grey),
                  SizedBox(height: 16),
                  Text(
                    "No recordings found",
                    style: TextStyle(fontSize: 18, color: Colors.grey),
                  ),
                ],
              ),
            )
          : RefreshIndicator(
              onRefresh: _loadRecordings,
              child: ListView.builder(
                padding: const EdgeInsets.all(16),
                itemCount: recordings.length,
                itemBuilder: (context, index) {
                  final recording = recordings[index];
                  final isPlaying = currentlyPlaying == recording.filePath;

                  return Card(
                    margin: const EdgeInsets.only(bottom: 12),
                    child: Column(
                      children: [
                        ListTile(
                          leading: CircleAvatar(
                            backgroundColor: isPlaying
                                ? Colors.green
                                : Colors.blue,
                            child: Icon(
                              isPlaying ? Icons.stop : Icons.play_arrow,
                              color: Colors.white,
                            ),
                          ),
                          title: Text(
                            recording.phoneNumber,
                            style: const TextStyle(fontWeight: FontWeight.bold),
                          ),
                          subtitle: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(recording.timestamp),
                              Text('Size: ${recording.fileSize}'),
                            ],
                          ),
                          trailing: IconButton(
                            icon: Icon(
                              isPlaying ? Icons.stop : Icons.play_arrow,
                              color: isPlaying ? Colors.red : Colors.green,
                            ),
                            onPressed: () => _playRecording(recording),
                          ),
                        ),
                        if (isPlaying) ...[
                          Padding(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 16,
                              vertical: 8,
                            ),
                            child: Column(
                              children: [
                                LinearProgressIndicator(
                                  value: audioDuration != null
                                      ? currentPosition.inMilliseconds /
                                            audioDuration!.inMilliseconds
                                      : 0.0,
                                  backgroundColor: Colors.grey[300],
                                  valueColor:
                                      const AlwaysStoppedAnimation<Color>(
                                        Colors.green,
                                      ),
                                ),
                                const SizedBox(height: 4),
                                Row(
                                  mainAxisAlignment:
                                      MainAxisAlignment.spaceBetween,
                                  children: [
                                    Text(
                                      '${currentPosition.inSeconds}s',
                                      style: const TextStyle(
                                        fontSize: 12,
                                        color: Colors.grey,
                                      ),
                                    ),
                                    Text(
                                      '${audioDuration?.inSeconds ?? 15}s',
                                      style: const TextStyle(
                                        fontSize: 12,
                                        color: Colors.grey,
                                      ),
                                    ),
                                  ],
                                ),
                              ],
                            ),
                          ),
                        ],
                      ],
                    ),
                  );
                },
              ),
            ),
    );
  }
}

class RecordingFile {
  final String fileName;
  final String filePath;
  final String fileSize;
  final String phoneNumber;
  final String timestamp;
  final int duration; // ✅ NEW FIELD

  RecordingFile({
    required this.fileName,
    required this.filePath,
    required this.fileSize,
    required this.phoneNumber,
    required this.timestamp,
    required this.duration,
  });
}
