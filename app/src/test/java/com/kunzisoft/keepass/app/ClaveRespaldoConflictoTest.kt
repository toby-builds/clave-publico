package com.kunzisoft.keepass.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ClaveRespaldoConflictoTest {

    @Test
    fun mismaHuellaNoBajaAunqueCambieEtag() {
        val decision = ClaveRespaldoConflicto.decidir(
            huellaLocal = "sha-local",
            huellaLocalSubida = "sha-local",
            huellaServidor = "sha-local",
            etagServidor = "etag-2",
            etagSubida = "etag-1",
            horaServidor = "2026-12-21T14:05:00.000Z",
            horaServidorSubida = "2026-12-21T14:00:00.000Z"
        )
        assertEquals(ClaveRespaldoConflicto.Decision.SIN_CAMBIOS, decision)
    }

    @Test
    fun mismaVersionYHuellaLocalNoBajanNada() {
        val decision = ClaveRespaldoConflicto.decidir(
            huellaLocal = "sha-local",
            huellaLocalSubida = "sha-local",
            huellaServidor = "",
            etagServidor = "etag-1",
            etagSubida = "etag-1",
            horaServidor = "2026-12-21T14:00:00.000Z",
            horaServidorSubida = "2026-12-21T14:00:00.000Z"
        )
        assertEquals(ClaveRespaldoConflicto.Decision.SIN_CAMBIOS, decision)
    }

    @Test
    fun siSoloCambioElTelefonoSeConservaLocalYSeGuardaElPortalAparte() {
        val decision = ClaveRespaldoConflicto.decidir(
            huellaLocal = "sha-despues-del-borrado",
            huellaLocalSubida = "sha-anterior",
            huellaServidor = "sha-anterior",
            etagServidor = "etag-1",
            etagSubida = "etag-2",
            horaServidor = "2026-12-21T14:00:00.000Z",
            horaServidorSubida = "2026-12-21T14:00:00.000Z"
        )
        assertEquals(
            ClaveRespaldoConflicto.Decision.SUBIR_Y_GUARDAR_PORTAL_ANTIGUA,
            decision
        )
    }

    @Test
    fun siAmbasCambianSeFusionanAunqueElRelojMarqueRemotoMasViejo() {
        val decision = ClaveRespaldoConflicto.decidir(
            huellaLocal = "sha-local-nuevo",
            huellaLocalSubida = "sha-base",
            huellaServidor = "sha-remoto-nuevo",
            etagServidor = "etag-remoto-nuevo",
            etagSubida = "etag-base",
            horaServidor = "2026-12-21T14:00:00.000Z",
            horaServidorSubida = "2026-12-21T13:00:00.000Z"
        )
        assertEquals(ClaveRespaldoConflicto.Decision.APLICAR_DEL_PORTAL, decision)
    }

    @Test
    fun remotoCambiadoSinCambiosLocalesPuedeAplicarseCuandoLaHoraAvanza() {
        val decision = ClaveRespaldoConflicto.decidir(
            huellaLocal = "sha-base",
            huellaLocalSubida = "sha-base",
            huellaServidor = "sha-remoto-nuevo",
            etagServidor = "etag-remoto-nuevo",
            etagSubida = "etag-base",
            horaServidor = "2026-12-21T14:05:00.000Z",
            horaServidorSubida = "2026-12-21T14:00:00.000Z"
        )
        assertEquals(ClaveRespaldoConflicto.Decision.APLICAR_DEL_PORTAL, decision)
    }

    @Test
    fun primeraComparacionSinVersionGuardadaEsIncierta() {
        val decision = ClaveRespaldoConflicto.decidir(
            huellaLocal = "sha-local",
            huellaLocalSubida = "",
            huellaServidor = "sha-servidor",
            etagServidor = "etag-existente",
            etagSubida = "",
            horaServidor = "2026-12-21T15:00:00.000Z",
            horaServidorSubida = ""
        )
        assertEquals(
            ClaveRespaldoConflicto.Decision.SUBIR_Y_GUARDAR_PORTAL_INCIERTA,
            decision
        )
    }
}
