package com.movify.backend.configuracion;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Datos de la petición que el DER guarda en las bitácoras (registro_accesos, códigos SMS).
 * La plataforma la manda la app en el header X-Plataforma (android | ios | web).
 */
public record ContextoPeticion(String ip, String userAgent, String plataforma) {

    public static ContextoPeticion de(HttpServletRequest req) {
        String ip = ipCliente(req);

        String ua = req.getHeader("User-Agent");
        if (ua != null && ua.length() > 300) ua = ua.substring(0, 300);

        String p = req.getHeader("X-Plataforma");
        p = p == null ? "" : p.trim().toLowerCase(Locale.ROOT);
        if (!p.equals("android") && !p.equals("ios") && !p.equals("web")) {
            String u = ua == null ? "" : ua.toLowerCase(Locale.ROOT);
            p = u.contains("android") ? "android" : (u.contains("iphone") || u.contains("ipad")) ? "ios" : "web";
        }
        return new ContextoPeticion(ip, ua, p);
    }

    /**
     * IP real del cliente. Detrás del proxy (Traefik en Dokploy, o Apache en el VPS anterior) llega en
     * X-Forwarded-For, pero el cliente puede mandar ese header inventado: el proxy pone la IP real al final,
     * por eso se toma el último valor. Solo se cree si la petición viene del propio servidor o de una red
     * privada (Traefik llega con la IP interna de Docker); si llega directo de internet se ignora.
     * Requisito del deploy: no publicar el puerto 8080 hacia afuera, solo por el proxy.
     */
    public static String ipCliente(HttpServletRequest req) {
        String remota = req.getRemoteAddr();
        String ip = remota;
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank() && esProxyInterno(remota)) {
            String[] partes = xff.split(",");
            ip = partes[partes.length - 1].trim();
        }
        if (ip != null && ip.length() > 45) ip = ip.substring(0, 45);
        return ip;
    }

    /** 127.0.0.1, ::1, 10.x, 172.16-31.x, 192.168.x o fc00::/7. getRemoteAddr siempre es una IP: no consulta DNS. */
    private static boolean esProxyInterno(String ip) {
        if (ip == null || ip.isBlank()) return false;
        try {
            InetAddress a = InetAddress.getByName(ip);
            boolean ipv6Privada = a instanceof Inet6Address && (a.getAddress()[0] & 0xFE) == 0xFC;
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || ipv6Privada;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
