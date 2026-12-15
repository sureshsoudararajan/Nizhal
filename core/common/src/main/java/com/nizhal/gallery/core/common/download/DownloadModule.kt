package com.nizhal.gallery.core.common.download

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {

    @Provides
    @Singleton
    fun provideResumableDownloader(@ApplicationContext context: Context): ResumableDownloader {
        return ResumableDownloader(
            networkProvider = { resolveNetworkTransport(context) }
        )
    }

    fun resolveNetworkTransport(context: Context): NetworkTransport {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return NetworkTransport.OFFLINE
        }
        val cm = context.getSystemService(ConnectivityManager::class.java)
            ?: return NetworkTransport.OFFLINE
        val active = cm.activeNetwork ?: return NetworkTransport.OFFLINE
        val caps = cm.getNetworkCapabilities(active) ?: return NetworkTransport.OFFLINE
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkTransport.OFFLINE
        }
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
            NetworkTransport.UNMETERED
        } else {
            NetworkTransport.METERED
        }
    }
}
