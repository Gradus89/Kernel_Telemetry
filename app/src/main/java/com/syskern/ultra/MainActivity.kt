package com.syskern.ultra

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress

class MainActivity : Activity() {

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        }

        if (!hasUsageStatsPermission()) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        val webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.mediaPlaybackRequiresUserGesture = false

            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    request.grant(request.resources)
                }
            }
            webViewClient = WebViewClient()
            addJavascriptInterface(KernelBridge(this@MainActivity), "AndroidKernelBridge")
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
    }

    private fun hasUsageStatsPermission(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    class KernelBridge(private val ctx: Context) {

        @JavascriptInterface
        fun getNetworkAndAppsAudit(): String {
            val result = JSONObject()
            val socketsArr = JSONArray()
            val appsArr = JSONArray()
            val pm = ctx.packageManager

            val tcpFiles = listOf("/proc/net/tcp", "/proc/net/tcp6")
            for (path in tcpFiles) {
                try {
                    File(path).readLines().drop(1).forEach { line ->
                        val parts = line.trim().split(Regex("\\s+"))
                        if (parts.size >= 8) {
                            val stateHex = parts[3]
                            if (stateHex == "01") {
                                val remoteParts = parts[2].split(":")
                                val ip = parseHexIp(remoteParts[0])
                                val port = remoteParts[1].toInt(16)
                                val uid = parts[7].toIntOrNull() ?: -1
                                val pkgNames = pm.getPackagesForUid(uid)
                                val appName = if (!pkgNames.isNullOrEmpty()) {
                                    try {
                                        pm.getApplicationLabel(pm.getApplicationInfo(pkgNames[0], 0)).toString()
                                    } catch (e: Exception) { pkgNames[0] }
                                } else "UID:$uid"

                                socketsArr.put(JSONObject().apply {
                                    put("app", appName)
                                    put("remoteIp", ip)
                                    put("port", port)
                                    put("state", "ESTAB")
                                })
                            }
                        }
                    }
                } catch (_: Exception) {}
            }

            var totalRx = 0L
            var totalTx = 0L
            val appTrafficMap = mutableMapOf<Int, Pair<Long, Long>>()

            try {
                val nsm = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
                val endTime = System.currentTimeMillis()
                val startTime = endTime - 12 * 3600 * 1000L

                val netTypes = listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)
                for (type in netTypes) {
                    val stats = nsm.querySummary(type, null, startTime, endTime)
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val uid = bucket.uid
                        if (uid > 1000) {
                            val prev = appTrafficMap[uid] ?: (0L to 0L)
                            appTrafficMap[uid] = (prev.first + bucket.rxBytes) to (prev.second + bucket.txBytes)
                            totalRx += bucket.rxBytes
                            totalTx += bucket.txBytes
                        }
                    }
                    stats.close()
                }

                appTrafficMap.entries
                    .sortedByDescending { it.value.first + it.value.second }
                    .take(8)
                    .forEach { (uid, bytes) ->
                        val pkgs = pm.getPackagesForUid(uid)
                        val label = if (!pkgs.isNullOrEmpty()) {
                            try {
                                pm.getApplicationLabel(pm.getApplicationInfo(pkgs[0], 0)).toString()
                            } catch (e: Exception) { pkgs[0] }
                        } else "System UID $uid"

                        appsArr.put(JSONObject().apply {
                            put("name", label)
                            put("rxMB", String.format("%.1f", bytes.first / 1048576.0))
                            put("txMB", String.format("%.1f", bytes.second / 1048576.0))
                        })
                    }
            } catch (_: Exception) {}

            result.put("sockets", socketsArr)
            result.put("apps", appsArr)
            result.put("totalRxMB", String.format("%.1f", totalRx / 1048576.0))
            result.put("totalTxMB", String.format("%.1f", totalTx / 1048576.0))
            return result.toString()
        }

        private fun parseHexIp(hex: String): String {
            return try {
                if (hex.length == 8) {
                    val b = ByteArray(4) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
                    b.reverse()
                    InetAddress.getByAddress(b).hostAddress ?: hex
                } else {
                    "IPv6"
                }
            } catch (e: Exception) { hex }
        }
    }
}



