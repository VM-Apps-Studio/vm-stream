# Disables OpenSSL RX TLS certificate compression for Python sockets used by yt-dlp
# so strict CDN bot filters (such as Bandcamp/Fastly) accept the handshake cleanly.
import ssl

_orig_new = ssl.SSLContext.__new__


def _compat_ssl_context(cls, *args, **kwargs):
    ctx = _orig_new(cls, *args, **kwargs)
    try:
        # SSL_OP_NO_RX_CERTIFICATE_COMPRESSION (OpenSSL 3.2+)
        ctx.options |= 1 << 33
    except (ValueError, OverflowError, AttributeError):
        pass
    return ctx


ssl.SSLContext.__new__ = _compat_ssl_context
