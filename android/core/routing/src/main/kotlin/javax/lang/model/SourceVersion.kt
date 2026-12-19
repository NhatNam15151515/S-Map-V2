@file:JvmName("SourceVersion")

package javax.lang.model

// GraphHopper 8 calls this java.compiler API when validating encoded values and area names.
// Android lacks java.compiler. On a JVM the platform class loader supplies the JDK implementation.
private val reserved = setOf(
    "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
    "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float",
    "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native",
    "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp",
    "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void",
    "volatile", "while", "_", "true", "false", "null"
)

fun isKeyword(name: CharSequence): Boolean = name.toString() in reserved
