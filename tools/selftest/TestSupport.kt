/** Helper comun pentru testele JVM (nu intră în APK). */
var failures = 0

fun check(name: String, condition: Boolean, detail: String = "") {
    if (condition) {
        println("  OK   $name")
    } else {
        failures++
        println("  EȘEC $name  $detail")
    }
}

fun report() {
    println()
    if (failures == 0) {
        println("TOATE TESTELE AU TRECUT")
    } else {
        println("$failures TESTE AU EȘUAT")
        kotlin.system.exitProcess(1)
    }
}
