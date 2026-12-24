package com.vmapps.stream.engine

import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

object NewPipeDownloader : Downloader() {

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = httpMethod
            instanceFollowRedirects = true
            connectTimeout = 12_000
            readTimeout = 18_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Connection", "keep-alive")
            setRequestProperty("Accept-Encoding", "gzip")
            headers.forEach { (key, values) ->
                values.forEachIndexed { idx, value ->
                    if (idx == 0) {
                        setRequestProperty(key, value)
                    } else {
                        addRequestProperty(key, value)
                    }
                }
            }
            if (dataToSend != null && dataToSend.isNotEmpty()) {
                doOutput = true
                setFixedLengthStreamingMode(dataToSend.size)
                outputStream.use { out ->
                    out.write(dataToSend)
                    out.flush()
                }
            }
        }

        val responseCode = conn.responseCode
        val responseMessage = conn.responseMessage ?: ""

        if (responseCode == 429) {
            conn.disconnect()
            throw ReCaptchaException("reCaptcha Challenge requested", url)
        }

        val responseHeaders = mutableMapOf<String, List<String>>()
        conn.headerFields?.forEach { (k, v) ->
            if (k != null && v != null) {
                responseHeaders[k] = v
            }
        }

        val rawStream = if (responseCode in 200..299) conn.inputStream else conn.errorStream
        val body = rawStream?.use { stream ->
            val bytes = stream.readBytes()
            val encoding = conn.contentEncoding?.lowercase().orEmpty()
            if (encoding == "gzip" && bytes.isNotEmpty()) {
                runCatching {
                    GZIPInputStream(bytes.inputStream()).bufferedReader(Charsets.UTF_8).readText()
                }.getOrElse { String(bytes, Charsets.UTF_8) }
            } else {
                String(bytes, Charsets.UTF_8)
            }
        } ?: ""

        val latestUrl = conn.url?.toString() ?: url
        conn.disconnect()

        return Response(
            responseCode,
            responseMessage,
            responseHeaders,
            body,
            latestUrl
        )
    }
}
