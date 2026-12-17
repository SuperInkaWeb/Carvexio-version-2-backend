package com.saas.automotriz.model;

/**
 * Roles internos de un usuario dentro de una empresa (multiempresa - E2).
 * Son independientes del {@link Role} global de plataforma (ADMIN/EMPRESA/CLIENTE):
 * el Role global habilita el acceso al panel de empresa; este rol gobierna qué puede
 * hacer el usuario DENTRO de su empresa (least-privilege, OWASP A04).
 */
public enum BusinessRole {
    ADMIN_EMPRESA,
    VENDEDOR,
    TECNICO,
    CAJERO,
    ALMACENERO
}
