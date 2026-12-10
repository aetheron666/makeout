package com.makeout.app.di

import android.content.Context
import androidx.room.Room
import com.makeout.app.core.database.ConversationDao
import com.makeout.app.core.database.DiscoveryCacheDao
import com.makeout.app.core.database.DiscoveryStateDao
import com.makeout.app.core.media.CoilThumbnailWarmer
import com.makeout.app.core.media.ThumbnailWarmer
import com.makeout.app.core.database.InterestDao
import com.makeout.app.core.database.MakeOutDatabase
import com.makeout.app.core.database.MatchCacheDao
import com.makeout.app.core.database.MessageDao
import com.makeout.app.core.database.ProfileCacheDao
import com.makeout.app.core.security.KeystoreCipher
import com.makeout.app.data.repository.AccountRepositoryImpl
import com.makeout.app.data.repository.AdsRepositoryImpl
import com.makeout.app.data.repository.AuthRepositoryImpl
import com.makeout.app.data.repository.BadgeRepositoryImpl
import com.makeout.app.data.repository.DiscoveryRepositoryImpl
import com.makeout.app.data.repository.HeartsRepositoryImpl
import com.makeout.app.data.repository.LikesRepositoryImpl
import com.makeout.app.data.repository.MatchesRepositoryImpl
import com.makeout.app.data.repository.MediaRepositoryImpl
import com.makeout.app.data.repository.MessagingRepositoryImpl
import com.makeout.app.data.repository.PrivacyRepositoryImpl
import com.makeout.app.data.repository.ProfileRepositoryImpl
import com.makeout.app.data.repository.SafetyRepositoryImpl
import com.makeout.app.domain.repository.AccountRepository
import com.makeout.app.domain.repository.AdsRepository
import com.makeout.app.domain.repository.AuthRepository
import com.makeout.app.domain.repository.BadgeRepository
import com.makeout.app.domain.repository.DiscoveryRepository
import com.makeout.app.domain.repository.HeartsRepository
import com.makeout.app.domain.repository.LikesRepository
import com.makeout.app.domain.repository.MatchesRepository
import com.makeout.app.domain.repository.MediaRepository
import com.makeout.app.domain.repository.MessagingRepository
import com.makeout.app.domain.repository.PrivacyRepository
import com.makeout.app.domain.repository.ProfileRepository
import com.makeout.app.domain.repository.SafetyRepository
import com.makeout.app.core.network.NetworkMonitor
import com.makeout.app.feature.auth.AuthDiagnostics
import com.makeout.app.feature.auth.DataStoreOtpCooldownStore
import com.makeout.app.feature.auth.GoogleAuthLauncher
import com.makeout.app.feature.auth.GoogleAuthLauncherImpl
import com.makeout.app.feature.auth.LogAuthDiagnostics
import com.makeout.app.feature.auth.NetworkStateProvider
import com.makeout.app.feature.auth.OtpCooldownStore
import com.makeout.app.feature.auth.TimeSource
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MakeOutDatabase =
        // Cache-only database: losing it on a schema change costs nothing but a
        // refetch, so destructive migration is the correct trade-off here.
        Room.databaseBuilder(context, MakeOutDatabase::class.java, MakeOutDatabase.NAME)
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun discoveryCacheDao(db: MakeOutDatabase): DiscoveryCacheDao = db.discoveryCacheDao()

    @Provides
    fun discoveryStateDao(db: MakeOutDatabase): DiscoveryStateDao = db.discoveryStateDao()

    @Provides
    fun matchCacheDao(db: MakeOutDatabase): MatchCacheDao = db.matchCacheDao()

    @Provides
    fun conversationDao(db: MakeOutDatabase): ConversationDao = db.conversationDao()

    @Provides
    fun messageDao(db: MakeOutDatabase): MessageDao = db.messageDao()

    @Provides
    fun interestDao(db: MakeOutDatabase): InterestDao = db.interestDao()

    @Provides
    fun profileCacheDao(db: MakeOutDatabase): ProfileCacheDao = db.profileCacheDao()
}

@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {
    @Provides
    @Singleton
    fun provideKeystoreCipher(): KeystoreCipher = KeystoreCipher()
}

@Module
@InstallIn(SingletonComponent::class)
object AuthBindingsModule {

    @Provides
    @Singleton
    fun provideTimeSource(): TimeSource = TimeSource { System.currentTimeMillis() }

    @Provides
    @Singleton
    fun provideNetworkStateProvider(monitor: NetworkMonitor): NetworkStateProvider =
        NetworkStateProvider { monitor.isCurrentlyOnline() }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {

    @Binds
    @Singleton
    abstract fun bindOtpCooldownStore(impl: DataStoreOtpCooldownStore): OtpCooldownStore

    @Binds
    @Singleton
    abstract fun bindAuthDiagnostics(impl: LogAuthDiagnostics): AuthDiagnostics

    @Binds
    @Singleton
    abstract fun bindGoogleAuthLauncher(impl: GoogleAuthLauncherImpl): GoogleAuthLauncher
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindProfileRepository(impl: ProfileRepositoryImpl): ProfileRepository

    @Binds
    @Singleton
    abstract fun bindDiscoveryRepository(impl: DiscoveryRepositoryImpl): DiscoveryRepository

    @Binds
    @Singleton
    abstract fun bindLikesRepository(impl: LikesRepositoryImpl): LikesRepository

    @Binds
    @Singleton
    abstract fun bindMatchesRepository(impl: MatchesRepositoryImpl): MatchesRepository

    @Binds
    @Singleton
    abstract fun bindMessagingRepository(impl: MessagingRepositoryImpl): MessagingRepository

    @Binds
    @Singleton
    abstract fun bindMediaRepository(impl: MediaRepositoryImpl): MediaRepository

    @Binds
    @Singleton
    abstract fun bindSafetyRepository(impl: SafetyRepositoryImpl): SafetyRepository

    @Binds
    @Singleton
    abstract fun bindAdsRepository(impl: AdsRepositoryImpl): AdsRepository

    @Binds
    @Singleton
    abstract fun bindBadgeRepository(impl: BadgeRepositoryImpl): BadgeRepository

    @Binds
    @Singleton
    abstract fun bindHeartsRepository(impl: HeartsRepositoryImpl): HeartsRepository

    @Binds
    @Singleton
    abstract fun bindAccountRepository(impl: AccountRepositoryImpl): AccountRepository

    @Binds
    @Singleton
    abstract fun bindPrivacyRepository(impl: PrivacyRepositoryImpl): PrivacyRepository

    @Binds
    @Singleton
    abstract fun bindThumbnailWarmer(impl: CoilThumbnailWarmer): ThumbnailWarmer
}
