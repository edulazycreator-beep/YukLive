package com.yuklive.app.core.license

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Edisi web dijual dengan kode lisensi, bukan lewat toko. */
@Module
@InstallIn(SingletonComponent::class)
object ShopModule {
    @Provides fun shop(): Shop = NoShop
}
