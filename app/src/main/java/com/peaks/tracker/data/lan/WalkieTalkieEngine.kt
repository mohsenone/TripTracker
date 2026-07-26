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
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Half-duplex walkie-talkie over UDP (PCM 16-bit mono 16 kHz) with AES-GCM encryption.
 *
 * Packet layout: `PEAKS` (5) + 4-digit session PIN ASCII (4) + [nonce (12) + encrypted payload + tag (16)].
 * The PIN is sent in clear for authentication; the actual voice data is encrypted using a key
 * derived from the PIN via PBKDF2.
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

    // Crypto parameters
    private val pbkdf2Iterations = 10000
    private val salt = "PeaksTalkSalt1234567890".toByteArray(Charset.forName("US-ASCII")) // 22 bytes
    private val keyLength = 256 // bits
    private val nonceLength = 12 // bytes for GCM
    private val tagLength = 16 // bytes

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
                        val data = packet.data
                        val magicOk = data[0] == 'P'.toByte() &&
                                data[1] == 'E'.toByte() &&
                                data[2] == 'A'.toByte() &&
                                data[3] == 'K'.toByte() &&
                                data[4] == 'S'.toByte()
                        if (!magicOk) continue
                        val pinBytes = data.copyOfRange(5, 9)
                        val pktPin = String(pinBytes, Charset.forName("US-ASCII"))
                        if (pktPin != pinRef.get()) continue
                        if (_talking.value) continue

                        // Encrypted payload starts at index 9
                        val encrypted = data.copyOfRange(9, packet.length)
                        if (encrypted.size < nonceLength + tagLength) continue // too short
                        val nonce = encrypted.copyOfRange(0, nonceLength)
                        val ciphertextWithTag = encrypted.copyOfRange(nonceLength, encrypted.size)
                        val plaintext = decrypt(pinRef.get(), nonce, ciphertextWithTag)
                        if (plaintext == null) {
                            // Decryption failed (wrong PIN or corrupted)
                            continue
                        }
                        track.write(plaintext, 0, plaintext.size)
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
            var sendSocket: DatagramSocket? = null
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
                if (record?.state != AudioRecord.STATE_INITIALIZED) {
                    _status.value = "Microphone not ready"
                    _talking.value = false
                    return@launch
                }
                record?.startRecording()
                val pcm = ShortArray(bufSize / 2)
                sendSocket = DatagramSocket()
                val addr = InetAddress.getByName(ip!!)
                val pin = pinRef.get()
                while (isActive && !stopTalk.get() && _talking.value) {
                    val n = record.read(pcm, 0, pcm.size)
                    if (n > 0) {
                        val plain = ByteArray(n * 2)
                        var idx = 0
                        for (i in 0 until n) {
                            val v = pcm[i].toInt()
                            plain[idx++] = (v and 0xFF).toByte()
                            plain[idx++] = ((v shr 8) and 0xFF).toByte()
                        }
                        val encrypted = encrypt(pin, plain)
                        // Build packet: header + encrypted
                        val packet = ByteArrayOutputStream()
                        val dout = DataOutputStream(packet)
                        dout.writeBytes("PEAKS")
                        dout.write(pin.toByteArray(Charset.forName("US-ASCII")))
                        dout.write(encrypted)
                        dout.flush()
                        val toSend = packet.toByteArray()
                        sendSocket.send(DatagramPacket(toSend, toSend.size, addr, targetPort))
                    }
                }
                sendSocket?.close()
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

    private fun encrypt(pin: String, plaintext: ByteArray): ByteArray {
        val secretKey = deriveKey(pin)
        val nonce = ByteArray(nonceLength)
        val secure = SecureRandom()
        secure.nextBytes(nonce)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec((tagLength * 8).toInt(), nonce)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, spec)
            val ciphertext = cipher.doFinal(plaintext)
            // Combine nonce + ciphertext
            val output = ByteArray(nonceLength + ciphertext.size)
            System.arraycopy(nonce, 0, output, 0, nonceLength)
            System.arraycopy(ciphertext, 0, output, nonceLength, ciphertext.size)
            return output
        } catch (e: Exception) {
            throw RuntimeException("Failed to encrypt", e)
        }
    }

    private fun decrypt(pin: String, nonce: ByteArray, ciphertextWithTag: ByteArray): ByteArray? {
        val secretKey = deriveKey(pin)
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec((tagLength * 8).toInt(), nonce)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            return cipher.doFinal(ciphertextWithTag)
        } catch (e: Exception) {
            // Decryption failed (likely wrong PIN or tampered data)
            return null
        }
    }

    private fun deriveKey(pin: String): SecretKey {
        val spec = PBEKeySpec(pin.toCharArray(), salt, pbkdf2Iterations, keyLength)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keySecret = factory.generateSecret(spec)
        return SecretKeySpec(keySecret.getEncoded(), "AES")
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