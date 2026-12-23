package io.github.adrianrevilla009.vivara.notification.bootstrap

import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** A mail server that speaks just enough SMTP, and that can be down. */
class MailServer : AutoCloseable {
    private val server = ServerSocket(0)
    val port get() = server.localPort
    val mails = CopyOnWriteArrayList<String>()

    @Volatile
    var isDown = false

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use(::talk)
                } catch (_: IOException) {
                    // The other side hung up, or the test is over.
                }
            }
        }
    }

    private fun talk(socket: Socket) {
        if (isDown) return
        val input = socket.inputStream.bufferedReader()
        val output = socket.outputStream.writer()

        fun say(line: String) = output.append(line).append("\r\n").flush()
        say("220 mail.test")
        generateSequence { input.readLine() }.takeWhile { it != "QUIT" }.forEach { line ->
            if (line == "DATA") {
                say("354 go on")
                mails += generateSequence { input.readLine() }.takeWhile { it != "." }.joinToString("\n")
            }
            say("250 fine")
        }
        say("221 bye")
    }

    override fun close() = server.close()
}
