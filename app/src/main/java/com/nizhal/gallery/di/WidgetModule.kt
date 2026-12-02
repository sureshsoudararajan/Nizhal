package com.nizhal.gallery.di

import com.nizhal.gallery.core.common.GalleryWidgetController
import com.nizhal.gallery.widget.GalleryWidgetControllerImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class WidgetModule {

    @Binds
    @Singleton
    abstract fun bindGalleryWidgetController(impl: GalleryWidgetControllerImpl): GalleryWidgetController
}
