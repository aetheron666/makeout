package com.makeout.app.core.chat

import ai.nexconn.chat.params.AreaCode

/**
 * The Nexconn data centre is a property of the app registered in the console,
 * not of the device. MakeOut's application lives in the Saudi Arabia centre, so
 * that is the fallback: initialising against the wrong centre produces connect
 * failures that look like bad credentials, and the SDK default is Singapore.
 *
 * Unknown values fall back to [AreaCode.SA] rather than failing at startup, so a
 * typo in a local config cannot crash the app before the splash clears.
 */
internal fun nexconnAreaCodeFor(value: String?): AreaCode = when (value?.trim()?.uppercase()) {
    "BJ" -> AreaCode.BJ
    "SG" -> AreaCode.SG
    "NA" -> AreaCode.NA
    "OM" -> AreaCode.OM
    else -> AreaCode.SA
}
