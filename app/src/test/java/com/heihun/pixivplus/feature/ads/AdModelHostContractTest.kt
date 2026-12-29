package com.heihun.pixivplus.feature.ads

import org.junit.Assert.*
import org.junit.Test

class AdModelHostContractTest {
    private val real = AdModelHostContract.forHost("6.208.0", 71335)!!
    @Test fun exactHostsUseDexGetterNamesNotJadxAliases() {
        assertEquals(mapOf("a" to "adImageUrl", "d" to "clickUrl"), real.getters)
        assertEquals(real, AdModelHostContract.forHost("6.192.1", 67458))
        assertNull(AdModelHostContract.forHost("6.208.0", 67458))
        assertNull(AdModelHostContract.forHost("6.192.1", 71335))
        assertNull(AdModelHostContract.forHost("other", 71335))
    }
    @Test fun verifiedStringFieldsAndReaders() {
        assertTrue(real.copy(model = Model::class.java.name).verify(Model::class.java))
    }
    @Test fun unrelatedClassWithSameShapeIsRejected() { assertFalse(real.verify(Model::class.java)) }
    @Test fun missingOrWrongGetterReturnTypeIsRejected() {
        assertFalse(real.copy(model = Bad::class.java.name).verify(Bad::class.java))
        assertFalse(real.copy(model = Model::class.java.name, getters = mapOf("getAdImageUrl" to "adImageUrl")).verify(Model::class.java))
    }
    private class Model(@JvmField val adImageUrl: String = "", @JvmField val clickUrl: String = "") {
        fun a(): String = adImageUrl
        fun d(): String = clickUrl
    }
    private class Bad(val adImageUrl: String = "", val clickUrl: String = "") {
        fun a(): Int = 1
        fun d(): String = clickUrl
    }
}
