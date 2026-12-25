/**
 * Cross-module event contracts (the shared kernel's event language): slim
 * routing payloads the publishing module emits and reacting modules import
 * without owning each other (the ADR cycle-break — payloads live here so a
 * publisher→reactor→publisher chain cannot close).
 */
@org.springframework.modulith.NamedInterface("event")
package com.decoupledx.teammanagement.shared.event;
