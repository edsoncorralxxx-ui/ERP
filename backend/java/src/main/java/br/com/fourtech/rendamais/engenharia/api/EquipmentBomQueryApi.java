package br.com.fourtech.rendamais.engenharia.api;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * BOM aplicada ao equipamento (ApplyBomToProject, Sprint 10), para a produção: liberar a ordem de produção exige a BOM
 * aplicada (formulário "producao" do B01).
 */
public interface EquipmentBomQueryApi {

    record AppliedBom(String bomCode, String bomName, int revision, Instant appliedAt) {
        /** Rótulo para a ordem de produção, ex.: "BOM00001 — Balança Renda+ (rev. 0)". */
        public String label() {
            return bomCode + " — " + bomName + " (rev. " + revision + ")";
        }
    }

    Optional<AppliedBom> applied(UUID equipmentId);
}
