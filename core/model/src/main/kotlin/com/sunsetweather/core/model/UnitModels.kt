package com.sunsetweather.core.model

enum class PrecipUnit(val label: String) {
    MM("mm"),
    INCH("in")
}

enum class PressureUnit(val label: String) {
    HPA("hPa"),
    MBAR("mbar"),
    MMHG("mmHg"),
    INHG("inHg")
}

enum class DistanceUnit(val label: String) {
    KM("km"),
    MI("mi")
}
