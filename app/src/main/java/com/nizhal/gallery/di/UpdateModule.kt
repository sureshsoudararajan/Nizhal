package com.nizhal.gallery.di

import com.nizhal.gallery.core.common.update.AppUpdateController
import com.nizhal.gallery.update.AppUpdateControllerImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateModule {

    @Binds
    @Singleton
    abstract fun bindAppUpdateController(impl: AppUpdateControllerImpl): AppUpdateController
}
