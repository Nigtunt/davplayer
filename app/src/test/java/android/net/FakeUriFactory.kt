package android.net

/** 仅用于本地 JVM 单测：提供非空 lastPathSegment，规避 mockable android.jar 中 Uri.EMPTY 为 null。 */
object FakeUriFactory {
    fun create(path: String): Uri = object : Uri() {
        override fun buildUpon(): Builder? = null
        override fun getAuthority(): String? = null
        override fun getEncodedAuthority(): String? = null
        override fun getEncodedFragment(): String? = null
        override fun getEncodedPath(): String = path
        override fun getEncodedQuery(): String? = null
        override fun getEncodedSchemeSpecificPart(): String = path
        override fun getEncodedUserInfo(): String? = null
        override fun getFragment(): String? = null
        override fun getHost(): String? = "localhost"
        override fun getLastPathSegment(): String = path.substringAfterLast('/')
        override fun getPath(): String = path
        override fun getPathSegments(): List<String> = listOf(path.trimStart('/'))
        override fun getPort(): Int = -1
        override fun getQuery(): String? = null
        override fun getScheme(): String = "http"
        override fun getSchemeSpecificPart(): String = path
        override fun getUserInfo(): String? = null
        override fun isHierarchical(): Boolean = true
        override fun isRelative(): Boolean = false
        override fun toString(): String = "http://localhost$path"
        override fun describeContents(): Int = 0
        override fun writeToParcel(dest: android.os.Parcel, flags: Int) = Unit
        override fun compareTo(other: Uri): Int = 0
    }
}
