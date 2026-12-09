package com.perros;

import com.sun.net.httpserver.HttpExchange;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** SQL autentica; Prolog decide los permisos; Java conserva la sesión. */
final class Auth {
    private record Sesion(String usuario, long vence) {}
    private static final Map<String,Sesion> sesiones = new ConcurrentHashMap<>();
    private static final SecureRandom azar = new SecureRandom();
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static final String base = System.getenv().getOrDefault("RBAC_URL", "http://localhost:8000");

    // Migración no destructiva: funciona también con un volumen Oracle existente.
    static void inicializar() throws Exception {
        try (Connection c = DBConnection.getConnection(); Statement st = c.createStatement()) {
            for (String comando : Files.readString(Path.of("sql/usuarios.sql")).split(";")) {
                if (comando.isBlank()) continue;
                try { st.execute(comando.trim()); }
                catch (SQLException e) { if (!(e.getErrorCode()==955 && comando.trim().startsWith("CREATE TABLE"))) throw e; }
            }
        }
    }
    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
    private static HttpResponse<String> consultar(String ruta) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base+ruta)).timeout(Duration.ofSeconds(4)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    static Map<String,String> formulario(HttpExchange ex) throws IOException {
        Map<String,String> m = new HashMap<>();
        byte[] bytes = ex.getRequestBody().readNBytes(8193);
        if (bytes.length > 8192) throw new IllegalArgumentException("Formulario demasiado grande");
        for (String par : new String(bytes,StandardCharsets.UTF_8).split("&")) {
            String[] kv=par.split("=",2);
            if(kv.length==2) m.put(URLDecoder.decode(kv[0],StandardCharsets.UTF_8),URLDecoder.decode(kv[1],StandardCharsets.UTF_8));
        }
        return m;
    }
    private static void json(HttpExchange ex,int codigo,String texto) throws IOException {
        ex.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control","no-store");
        byte[] bytes=texto.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(codigo,bytes.length);
        try(OutputStream out=ex.getResponseBody()){out.write(bytes);}
    }
    private static String token(HttpExchange ex) {
        for(String linea:ex.getRequestHeaders().getOrDefault("Cookie",List.of()))
            for(String parte:linea.split(";")) if(parte.trim().startsWith("PERRITOS_SID=")) return parte.trim().substring(13);
        return "";
    }
    private static Sesion sesion(HttpExchange ex) {
        Sesion s=sesiones.get(token(ex));
        if(s!=null && s.vence()>System.currentTimeMillis()) return s;
        if(s!=null) sesiones.remove(token(ex));
        return null;
    }
    private static void cookie(HttpExchange ex,String valor,int edad) {
        boolean https="https".equalsIgnoreCase(ex.getRequestHeaders().getFirst("X-Forwarded-Proto"));
        ex.getResponseHeaders().add("Set-Cookie","PERRITOS_SID="+valor+"; Path=/; HttpOnly; SameSite=Lax; Max-Age="+edad+(https?"; Secure":""));
    }
    static void login(HttpExchange ex) throws IOException {
        if(!ex.getRequestMethod().equals("POST")){json(ex,405,"{\"error\":\"Método no permitido\"}");return;}
        try {
            Map<String,String> f=formulario(ex);
            boolean visita="1".equals(f.get("visitante"));
            String u=visita?"visitante":f.getOrDefault("usuario","").trim().toLowerCase(Locale.ROOT);
            String clave=f.getOrDefault("clave","");
            if(!u.matches("[a-z0-9_]{1,40}") || clave.length()>256){json(ex,401,"{\"error\":\"Credenciales inválidas\"}");return;}
            if (!visita) {
            try(Connection c=DBConnection.getConnection();PreparedStatement ps=c.prepareStatement("SELECT clave_hash,sal FROM usuarios WHERE usuario=?")){
                ps.setString(1,u);
                try(ResultSet rs=ps.executeQuery()){
                    if(!rs.next()){json(ex,401,"{\"error\":\"Credenciales inválidas\"}");return;}
                    {
                        PBEKeySpec spec=new PBEKeySpec(clave.toCharArray(),HexFormat.of().parseHex(rs.getString("sal")),210000,256);
                        byte[] hash=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();spec.clearPassword();
                        if(!MessageDigest.isEqual(hash,HexFormat.of().parseHex(rs.getString("clave_hash")))){json(ex,401,"{\"error\":\"Credenciales inválidas\"}");return;}
                    }
                }
            }
            }
            // Prolog es la única autoridad sobre roles y permisos.
            int estado = consultar("/rbac/permisos?usuario="+enc(u)).statusCode();
            if (estado != 200) {
                json(ex, estado==401||estado==403 ? 403 : 503,
                    "{\"error\":\"Usuario no habilitado en Prolog o servicio no disponible\"}");
                return;
            }
            sesiones.remove(token(ex));
            sesiones.entrySet().removeIf(e->e.getValue().vence()<=System.currentTimeMillis());
            byte[] b=new byte[32];azar.nextBytes(b);String id=HexFormat.of().formatHex(b);
            sesiones.put(id,new Sesion(u,System.currentTimeMillis()+8*3600_000L));cookie(ex,id,8*3600);
            json(ex,200,"{\"ok\":true}");
        }catch(IllegalArgumentException e){json(ex,400,"{\"error\":\"Datos inválidos\"}");}
        catch(Exception e){e.printStackTrace();json(ex,503,"{\"error\":\"SQL o Prolog no disponible\"}");}
    }
    static void salir(HttpExchange ex)throws IOException{
        if(!ex.getRequestMethod().equals("POST")){json(ex,405,"{}");return;}
        sesiones.remove(token(ex));cookie(ex,"",0);json(ex,200,"{\"ok\":true}");
    }
    static void estado(HttpExchange ex)throws IOException{
        Sesion s=sesion(ex);if(s==null){json(ex,401,"{}");return;}
        try{
            var r=consultar("/rbac/permisos?usuario="+enc(s.usuario()));
            if(r.statusCode()!=200){json(ex,r.statusCode()==401?401:503,"{}");return;}
            // El rol y los permisos se leen de Prolog en cada consulta.
            json(ex,200,r.body());
        }catch(Exception e){json(ex,503,"{}");}
    }
    static void identidad(HttpExchange ex)throws IOException{
        Sesion s=sesion(ex);if(s==null){json(ex,401,"{}");return;}
        ex.getResponseHeaders().set("X-Usuario",s.usuario());json(ex,200,"{}");
    }
    static boolean permitir(HttpExchange ex,String permiso)throws IOException{
        Sesion s=sesion(ex);if(s==null){json(ex,401,"{\"mensaje\":\"Inicia sesión\"}");return false;}
        int codigo;
        try{codigo=consultar("/rbac/puede?usuario="+enc(s.usuario())+"&permiso="+enc(permiso)).statusCode();}
        catch(Exception e){codigo=503;}
        if(codigo==200)return true;
        json(ex,codigo==401||codigo==403?codigo:503,"{\"mensaje\":\"Operación bloqueada por Prolog\"}");return false;
    }
    static boolean activa(HttpExchange ex){return sesion(ex)!=null;}
}
