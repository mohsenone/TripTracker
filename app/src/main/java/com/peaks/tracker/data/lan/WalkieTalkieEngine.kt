package com.peaks.tracker.data.lan

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Half-duplex walkie-talkie over UDP (PCM 16-bit mono 16 kHz).
 *
 * Packet layout: `PEAKS` (5) + 4-digit session PIN ASCII (4) + PCM payload.
 * Packets with a mismatched PIN are dropped — both devices must set the same PIN.
 */
class WalkieTalkieEngine(
    private val scope: CoroutineScope
) {
    private val sampleRate = 16_000
    private val channelConfigIn = AudioFormat.CHANNEL_IN_MONO
    private val channelConfigOut = AudioFormat.CHANNEL_OUT_MONO
    private val encoding = AudioFormat.ENCODING_PCM_16BIT

    private val _talking = MutableStateFlow(false)
    val talking: StateFlow<Boolean> = _talking.asStateFlow()

    private val _receiving = MutableStateFlow(false)
    val receiving: StateFlow<Boolean> = _receiving.asStateFlow()

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _status = MutableStateFlow("Ready")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _sessionPin = MutableStateFlow(generatePin())
    val sessionPin: StateFlow<String> = _sessionPin.asStateFlow()

    private var targetIp: String? = null
    private var targetPort: Int = LanUtils.WALKIE_PORT

    private var listenJob: Job? = null
    private var talkJob: Job? = null
    private var socket: DatagramSocket? = null
    private val stopTalk = AtomicBoolean(false)
    private val pinRef = AtomicReference(_sessionPin.value)

    fun setSessionPin(pin: String) {
        val cleaned = pin.filter { it.isDigit() }.take(4)
        if (cleaned.length != 4) {
            _status.value = "PIN must be 4 digits"
            return
        }
        _sessionPin.value = cleaned
        pinRef.set(cleaned)
        _status.value = "PIN set · $cleaned"
    }

    fun regeneratePin() {
        val p = generatePin()
        _sessionPin.value = p
        pinRef.set(p)
        _status.value = "New PIN · $p"
    }

    fun setTarget(ip: String?, port: Int = LanUtils.WALKIE_PORT) {
        targetIp = ip
        targetPort = port
        _status.value = if (ip != null) "Target: $ip · PIN ${pinRef.get()}" else "No peer selected"
    }

    fun start() {
        if (_active.value) return
        _active.value = true
        _status.value = "Listening · PIN ${pinRef.get()}"
        listenJob = scope.launch(Dispatchers.IO) {
            try {
                val s = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(java.net.InetSocketAddress(LanUtils.WALKIE_PORT))
                    soTimeout = 500
                }
                socket = s
                val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelConfigOut, encoding)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(encoding)
                            .setChannelMask(channelConfigOut)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf.coerceAtLeast(sampleRate))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track.play()

                val buf = ByteArray(4096)
                var lastPacket = 0L
                while (isActive && _active.value) {
                    try {
                        val packet = DatagramPacket(buf, buf.size)
                        s.receive(packet)
                        // Header: PEAKS (5) + PIN (4) = 9
                        if (packet.length < 9) continue
                        val magicOk = packet.data[0] == 'P'.code.toByte() &&
                            packet.data[1] == 'E'.code.toByte() &&
                            packet.data[2] == 'A'.code.toByte() &&
                            packet.data[3] == 'K'.code.toByte() &&
                            packet.data[4] == 'S'.code.toByte()
                        if (!magicOk) continue
                        val pinBytes = packet.data.copyOfRange(5, 9)
                        val pktPin = String(pinBytes, Charsets.US_ASCII)
                        if (pktPin != pinRef.get()) continue
                        if (_talking.value) continue
                        val pcm = packet.data.copyOfRange(9, packet.length)
                        track.write(pcm, 0, pcm.size)
                        lastPacket = System.currentTimeMillis()
                        _receiving.value = true
                    } catch (_: Exception) {
                        if (System.currentTimeMillis() - lastPacket > 400) {
                            _receiving.value = false
                        }
                    }
                }
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
            } catch (e: Exception) {
                Log.e(TAG, "walkie listen failed", e)
                _status.value = "Error: ${e.message}"
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                socket = null
                _receiving.value = false
            }
        }
    }

    fun stop() {
        _active.value = false
        stopTalking()
        listenJob?.cancel()
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        _status.value = "Stopped"
    }

    fun startTalking() {
        val ip = targetIp
        if (ip.isNullOrBlank()) {
            _status.value = "Select a device first"
            return
        }
        if (!_active.value) start()
        if (_talking.value) return
        stopTalk.set(false)
        _talking.value = true
        _status.value = "Talking…"
        talkJob = scope.launch(Dispatchers.IO) {
            var record: AudioRecord? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfigIn, encoding)
                val bufSize = minBuf.coerceAtLeast(sampleRate / 5) * 2
                record = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    channelConfigIn,
                    encoding,
                    bufSize
                )
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    _status.value = "Microphone not ready"
                    _talking.value = false
                    return@launch
                }
                record.startRecording()
                val pcm = ShortArray(bufSize / 2)
                val sendSocket = DatagramSocket()
                val addr = InetAddress.getByName(ip)
                val pin = pinRef.get()
                val header = ByteArray(9)
                header[0] = 'P'.code.toByte()
                header[1] = 'E'.code.toByte()
                header[2] = 'A'.code.toByte()
                header[3] = 'K'.code.toByte()
                header[4] = 'S'.code.toByte()
                val pinBytes = pin.toByteArray(Charsets.US_ASCII)
                System.arraycopy(pinBytes, 0, header, 5, 4)
                while (isActive && !stopTalk.get() && _talking.value) {
                    val n = record.read(pcm, 0, pcm.size)
                    if (n > 0) {
                        val bytes = ByteArray(9 + n * 2)
                        System.arraycopy(header, 0, bytes, 0, 9)
                        var o = 9
                        for (i in 0 until n) {
                            val v = pcm[i].toInt()
                            bytes[o++] = (v and 0xFF).toByte()
                            bytes[o++] = ((v shr 8) and 0xFF).toByte()
                        }
                        sendSocket.send(DatagramPacket(bytes, bytes.size, addr, targetPort))
                    }
                }
                sendSocket.close()
            } catch (e: Exception) {
                Log.e(TAG, "talk failed", e)
                _status.value = "Send error: ${e.message}"
            } finally {
                try {
                    record?.stop()
                    record?.release()
                } catch (_: Exception) {
                }
                _talking.value = false
                if (_active.value) _status.value = "Listening · PIN ${pinRef.get()}"
            }
        }
    }

    fun stopTalking() {
        stopTalk.set(true)
        _talking.value = false
        talkJob?.cancel()
        talkJob = null
    }

    companion object {
        private const val TAG = "WalkieTalkie"
        private val secureRandom = SecureRandom()

        fun generatePin(): String {
            val n = secureRandom.nextInt(10_000)
            return String.format(Locale.US, "%04d", n)
        }
    }
}
