package sk.usagesync.core.data

/**
 * The encrypted database can't be opened because its key can't be loaded. Permanent:
 * retrying won't help, so workers should stop and screens should say so.
 */
class DatabaseKeyException(message: String, cause: Throwable?) : Exception(message, cause)
