package com.euedrc.bugsc.data

import android.content.Context
import android.util.Log

object PrivateDistributionBridge {
    fun installIfPresent(context: Context) {
        runCatching {
            val clazz = Class.forName("com.euedrc.bugsc.privateimpl.PrivateDistributionServices")
            val method = clazz.getMethod("install", Context::class.java)
            method.invoke(null, context)
        }.onSuccess {
            Log.i(TAG, "Private full data sources installed")
        }.onFailure {
            Log.e(TAG, "Private full data sources unavailable; protected features are disabled", it)
        }
    }

    private const val TAG = "DistributionServices"
}
