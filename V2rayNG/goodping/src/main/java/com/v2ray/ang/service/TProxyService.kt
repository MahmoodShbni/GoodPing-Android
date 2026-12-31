package com.v2ray.ang.service

/**
 * hev-socks5-tunnel: takes the packets of the VPN to the local proxy of the core.
 *
 * The library looks for a class with this name and these methods, see compile-hevtun.sh.
 */
internal object TProxyService {
    init {
        System.loadLibrary("hev-socks5-tunnel")
    }

    /** @param configPath a file in YAML. */
    @JvmStatic
    @Suppress("FunctionName")
    external fun TProxyStartService(configPath: String, fd: Int): Boolean

    /** Comes back once the tunnel has ended. */
    @JvmStatic
    @Suppress("FunctionName")
    external fun TProxyStopService(): Boolean

    @JvmStatic
    @Suppress("FunctionName", "unused")
    external fun TProxyIsRunning(): Boolean

    @JvmStatic
    @Suppress("FunctionName", "unused")
    external fun TProxyGetStats(): LongArray?
}
