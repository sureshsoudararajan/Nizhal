package com.nizhal.gallery.di

import com.nizhal.gallery.core.media.ml.VaultMlMediaProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class MlAppModule {

    @Binds
    @Singleton
    abstract fun bindVaultMlMediaProvider(impl: VaultMlMediaProviderImpl): VaultMlMediaProvider
}
