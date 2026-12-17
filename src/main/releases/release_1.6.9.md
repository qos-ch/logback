# Logback 1.6.9

Most of the changes in this release concern the `logback-classic-kryo` module, introduced in
version 1.6.7. Its encoder writes a new, more robust stream format, and both its encoder and its
decoder now withstand unreasonably large values.

## Upgrading `logback-classic-kryo`

- **Upgrade the readers before or together with the writers.** `KryoEncoder` now writes stream
  version 6, which `KryoDecoder` from 1.6.7 and 1.6.8 cannot read. The new `KryoDecoder` reads
  both version 5 and version 6, even when mixed in one file.
- **Configurations which set `<streamVersion>5</streamVersion>` keep working**, but `KryoEncoder`
  logs a warning and writes version 6 instead. The setting can be removed.
- **Very large values are now truncated** by `KryoEncoder`, as detailed below.
- **Version 5 files containing very long strings** are no longer read in full. If a compressed
  string expands beyond 96 KiB, its event and the events after it are skipped, up to the next
  stream header, by default written every 8,192 events.

## Changes in `logback-classic-kryo`

### Stream version 6

Version 6 encodes events as version 5 does, but detects damage more reliably, for example after a
crash in the middle of a write:

- A 15-bit CRC covers the length and the whole payload of each event. Version 5 has a 3-bit CRC
  covering only a few bytes of each event.
- Each stream header carries a random seed for the CRC. Events whose header was lost are thus
  rejected instead of being decoded incorrectly.

### Logged strings containing `STWD`

In 1.6.7 and 1.6.8, `KryoDecoder` treated an intact event as damaged if it contained `STWD`, the
marker which begins a stream header. Anyone able to get this string into a log message could thus
make that event and those after it unreadable. This is fixed for existing version 5 files as well:
they only need to be read with the new decoder. See also
[PR #1083](https://github.com/qos-ch/logback/pull/1083).

### Limits on the size of event fields

`KryoEncoder` now limits each field of an event before encoding it. Sizes are in Java `char`s.

| Field | Limit |
|---|---|
| Message | 32K |
| Thread name, logger name | 512 each |
| Arguments | 32 elements, 32K in total |
| Key-value pairs | 32 pairs, 256 per key, 32K in total for the values |
| MDC | 32 entries, 256 per key, 4K in total for the values |
| Markers | 32 markers, 256 per name |
| Caller data | 32 frames |
| Throwable message, overriding message | 4K each |
| Throwable class name | 1K |
| Stack trace | 1,024 frames per throwable |
| Suppressed exceptions | 2 per throwable |
| Nested throwables | 6 levels deep, 8 throwables per event |

- A truncated string ends with a marker giving its original length, for example
  `...[truncated: 50000 chars]`.
- Where a limit applies to a total, only the largest values are truncated. One very large value
  does not affect the small ones next to it.
- If causes are nested too deeply, the root cause is kept.
- `KryoEncoder` logs a warning the first time each limit is exceeded.

The limits cannot be configured. They do not apply to the `Vanilla` serializer type, which is for
internal use only.

### Events which cannot be encoded

An event may still be too large for the 64 KiB buffer of `KryoEncoder`. Previously, such a failure
could also make later events unreadable. Now only the event in question is lost.

### Damaged or malicious files

`KryoDecoder` no longer allocates memory based on lengths it has not verified, and limits the size
to which a compressed string may expand. A small file can thus no longer cause an
`OutOfMemoryError` in these ways. The limit on compressed strings is based on
[PR #1091](https://github.com/qos-ch/logback/pull/1091) by arfa k.

## Changes in `logback-classic`

- Added the method `isInternalDebugEnabled(String)` to `TylerConfiguratorBase`, to reduce
  boilerplate code in configurators derived from it. It tells whether internal debugging is
  enabled, according to the `logback.debug` system property or, if that is not set, to the value
  of the `debug` attribute passed as parameter.
