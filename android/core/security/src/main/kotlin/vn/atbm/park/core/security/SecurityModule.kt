package vn.atbm.park.core.security

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal abstract class SecurityModule {
    @Binds abstract fun cipher(impl: KeystoreSecretCipher): SecretCipher
    @Binds abstract fun tokenStore(impl: EncryptedTokenStore): TokenStore
    @Binds abstract fun integrity(impl: HeuristicDeviceIntegrity): DeviceIntegrity
}
