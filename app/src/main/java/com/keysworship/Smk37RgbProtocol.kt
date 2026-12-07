package com.keysworship

/**
 * Codificador comunitário do RGB físico do M-VAVE SMK-37 Pro.
 *
 * Formato observado em unidade SMK-37 Pro com firmware stock v15.
 * Não é uma especificação oficial da M-VAVE. V016, Elite, BLE MIDI e outras
 * revisões precisam ser confirmadas no hardware antes de considerar compatíveis.
 *
 * Cada componente RGB (R/G/B) é uma mensagem SysEx independente.
 */
internal object Smk37RgbProtocol {
    const val MIN_COMPONENT_INTERVAL_MS: Long = 105L
    private const val SYSEX_START = 0xF0
    private const val SYSEX_END = 0xF7

    fun encodeComponent(pad: Int, component: Int, value: Int): ByteArray {
        require(pad in 0..15) { "Pad fora do intervalo: " + pad }
        require(component in 0..2) { "Componente RGB inválido: " + component }
        require(value in 0..255) { "Intensidade RGB inválida: " + value }

        val address = 0x11B + 74 * pad + component
        val body = intArrayOf(
            0x05,
            address and 0xFF,
            (address ushr 8) and 0xFF,
            (address ushr 16) and 0xFF,
            (address ushr 24) and 0xFF,
            0x01, 0x00, 0x00, value
        )
        val checksum = body.sum().inv() and 0xFF
        val payload = intArrayOf(
            0x00, 0x59, 0x22, 0x09, 0x00, 0x00,
            *body,
            checksum
        )
        val packed = pack7Bit(payload)
        return ByteArray(packed.size + 2).also { result ->
            result[0] = SYSEX_START.toByte()
            packed.copyInto(result, destinationOffset = 1)
            result[result.lastIndex] = SYSEX_END.toByte()
        }
    }

    fun encodeColor(pad: Int, argb: Int): List<ByteArray> {
        require(pad in 0..15) { "Pad fora do intervalo: " + pad }
        return listOf(
            encodeComponent(pad, 0, (argb ushr 16) and 0xFF),
            encodeComponent(pad, 1, (argb ushr 8) and 0xFF),
            encodeComponent(pad, 2, argb and 0xFF)
        )
    }

    private fun pack7Bit(input: IntArray): ByteArray {
        val output = ArrayList<Byte>((input.size * 8 + 6) / 7)
        var accumulator = 0
        var availableBits = 0
        for (value in input) {
            accumulator = accumulator or ((value and 0xFF) shl availableBits)
            availableBits += 8
            while (availableBits >= 7) {
                output.add((accumulator and 0x7F).toByte())
                accumulator = accumulator ushr 7
                availableBits -= 7
            }
        }
        if (availableBits > 0) output.add((accumulator and 0x7F).toByte())
        return output.toByteArray()
    }
}
