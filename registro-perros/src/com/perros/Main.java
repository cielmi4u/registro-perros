package com.perros;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.List;

/**
 * Servidor web local (sin depender de internet ni de un servidor externo
 * tipo Tomcat). Usa el HttpServer que ya trae el propio JDK.
 *
 * Se ejecuta en la computadora y se abre desde el navegador:
 *   - En la misma compu:  http://localhost:8080
 *   - Desde el celular (misma red WiFi que la compu): http://IP_DE_LA_COMPU:8080
 */
public class Main {

    public static void main(String[] args) throws Exception {
        int port = DBConnection.getServerPort();
        String carpetaFotos = DBConnection.getFotosCarpeta();
        new File(carpetaFotos).mkdirs();

        Auth.inicializar();
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/login", Auth::login);
        server.createContext("/api/sesion", Auth::estado);
        server.createContext("/api/salir", Auth::salir);
        server.createContext("/api/autorizacion", Auth::identidad);
        server.createContext("/api/editar", new CambiosHandler(false));
        server.createContext("/api/borrar", new CambiosHandler(true));
        server.createContext("/", new EstaticoHandler());
        server.createContext("/api/registrar", new RegistrarHandler(carpetaFotos));
        server.createContext("/api/perros", new ListaPerrosHandler(false));
        server.createContext("/interno/perros", new ListaPerrosHandler(true));
        server.createContext("/fotos/", new FotosHandler(carpetaFotos));
        server.createContext("/api/salud", new SaludHandler());
        server.setExecutor(null);
        server.start();

        System.out.println("=================================================");
        System.out.println(" Servidor iniciado correctamente");
        System.out.println(" Abre en esta computadora: http://localhost:" + port);
        imprimirIpsLocales(port);
        System.out.println(" (usa una de esas IP desde el celular, conectado");
        System.out.println("  a la MISMA red WiFi que esta computadora)");
        System.out.println("=================================================");
    }

    private static void imprimirIpsLocales(int port) {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) continue;
                Enumeration<java.net.InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress addr = addrs.nextElement();
                    if (addr.getHostAddress().indexOf(':') < 0) { // solo IPv4
                        System.out.println(" Desde el celular: http://" + addr.getHostAddress() + ":" + port);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Sirve los archivos estaticos de la carpeta web/ (html, css, js). */
    static class EstaticoHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange ex) throws IOException {
            String uri = ex.getRequestURI().getPath();
            if (uri.equals("/")) uri = Auth.activa(ex) ? "/index.html" : "/login.html";
            if (uri.equals("/index.html") && !Auth.activa(ex)) {
                ex.getResponseHeaders().set("Location", "/login.html");
                ex.sendResponseHeaders(303, -1); ex.close(); return;
            }

            Path path = Path.of("web" + uri).normalize();
            if (!path.startsWith(Path.of("web")) || !Files.exists(path) || Files.isDirectory(path)) {
                responder(ex, 404, "text/plain; charset=utf-8", "404 No encontrado");
                return;
            }

            String contentType = adivinarTipo(uri);
            byte[] contenido = Files.readAllBytes(path);
            ex.getResponseHeaders().set("Content-Type", contentType);
            ex.sendResponseHeaders(200, contenido.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(contenido);
            }
        }

        private String adivinarTipo(String uri) {
            if (uri.endsWith(".html")) return "text/html; charset=utf-8";
            if (uri.endsWith(".css")) return "text/css; charset=utf-8";
            if (uri.endsWith(".js")) return "application/javascript; charset=utf-8";
            return "application/octet-stream";
        }
    }

    /** Recibe el formulario (multipart/form-data) con la foto y los datos del perro. */
    static class RegistrarHandler implements HttpHandler {
        private final String carpetaFotos;

        RegistrarHandler(String carpetaFotos) {
            this.carpetaFotos = carpetaFotos;
        }

        @Override
        public void handle(HttpExchange ex) throws IOException {
            if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
                responder(ex, 405, "text/plain; charset=utf-8", "Metodo no permitido");
                return;
            }

           
            if (!Auth.permitir(ex, "registrar")) return;
            try {
                String contentType = ex.getRequestHeaders().getFirst("Content-Type");
                String boundary = MultipartParser.extractBoundary(contentType);
                if (boundary == null) {
                    responder(ex, 400, "text/plain; charset=utf-8", "Solicitud invalida");
                    return;
                }

                byte[] body = leerTodo(ex.getRequestBody());
                List<MultipartParser.Part> partes = MultipartParser.parse(body, boundary);

                PerroDAO.DatosPerro datos = new PerroDAO.DatosPerro();
                String rutaFotoGuardada = null;

                for (MultipartParser.Part p : partes) {
                    if (p.name == null) continue;
                    if (p.fileName != null) {
                        // Es el archivo de la foto
                        rutaFotoGuardada = guardarArchivo(p);
                    } else {
                        String valor = p.asText();
                        switch (p.name) {
                            case "nombre": datos.nombre = valor; break;
                            case "raza": datos.raza = valor; break;
                            case "calle": datos.calle = valor; break;
                            case "entreCalle1": datos.entreCalle1 = valor; break;
                            case "entreCalle2": datos.entreCalle2 = valor; break;
                            case "colorPrincipal": datos.colorPrincipal = valor; break;
                            case "colorSecundario": datos.colorSecundario = valor; break;
                            case "colorTerciario": datos.colorTerciario = valor; break;
                            case "latitud": if (!valor.isEmpty()) datos.latitud = Double.parseDouble(valor); break;
                            case "longitud": if (!valor.isEmpty()) datos.longitud = Double.parseDouble(valor); break;
                            default: break;
                        }
                    }
                }
                datos.rutaFoto = rutaFotoGuardada;

                if (datos.nombre == null || datos.nombre.trim().isEmpty()
                        || datos.calle == null || datos.calle.trim().isEmpty()
                        || datos.colorPrincipal == null || datos.colorPrincipal.trim().isEmpty()
                        || rutaFotoGuardada == null) {
                    responder(ex, 400, "application/json; charset=utf-8",
                            "{\"ok\":false,\"mensaje\":\"Faltan datos obligatorios (nombre, calle, color principal o foto)\"}");
                    return;
                }

                PerroDAO dao = new PerroDAO();
                dao.registrar(datos);
                // Nota a proposito: se responde igual sea que se haya insertado
                // o que haya sido un duplicado (no se "marca" el duplicado).
                responder(ex, 200, "application/json; charset=utf-8", "{\"ok\":true}");

            } catch (Exception e) {
                e.printStackTrace();
                responder(ex, 500, "application/json; charset=utf-8",
                        "{\"ok\":false,\"mensaje\":" + jsonTexto("Error del servidor: " + causa(e)) + "}");
            }
        }

        private String guardarArchivo(MultipartParser.Part p) throws IOException {
            String extension = "";
            int punto = p.fileName.lastIndexOf('.');
            if (punto >= 0) extension = p.fileName.substring(punto);
            String nombreArchivo = "perro_" + System.currentTimeMillis() + extension;
            File destino = new File(carpetaFotos, nombreArchivo);
            try (FileOutputStream fos = new FileOutputStream(destino)) {
                fos.write(p.data);
            }
            return destino.getPath();
        }

        private byte[] leerTodo(InputStream in) throws IOException {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    /** Operaciones protegidas: Java pregunta a Prolog antes de modificar Oracle. */
    static class CambiosHandler implements HttpHandler {
        private final boolean borrar;
        CambiosHandler(boolean borrar){this.borrar=borrar;}
        public void handle(HttpExchange ex) throws IOException {
            if(!ex.getRequestMethod().equals("POST")){responder(ex,405,"application/json","{}");return;}
            if(!Auth.permitir(ex,borrar?"borrar":"editar"))return;
            try {
                var f=Auth.formulario(ex);int id=Integer.parseInt(f.getOrDefault("id",""));
                if(id<=0)throw new IllegalArgumentException();
                PerroDAO dao=new PerroDAO(); boolean ok;
                if(borrar)ok=dao.borrar(id);
                else {
                    PerroDAO.DatosPerro d=new PerroDAO.DatosPerro();
                    d.nombre=f.getOrDefault("nombre","").trim(); d.raza=f.getOrDefault("raza","").trim();
                    d.calle=f.getOrDefault("calle","").trim(); d.entreCalle1=f.getOrDefault("entreCalle1","").trim();d.entreCalle2=f.getOrDefault("entreCalle2","").trim();
                    d.colorPrincipal=f.getOrDefault("colorPrincipal","").trim();d.colorSecundario=f.getOrDefault("colorSecundario","").trim();d.colorTerciario=f.getOrDefault("colorTerciario","").trim();
                    for(String v:List.of(d.nombre,d.raza,d.calle,d.entreCalle1,d.entreCalle2,d.colorPrincipal,d.colorSecundario,d.colorTerciario))if(v.length()>45)throw new IllegalArgumentException();
                    if(d.nombre.isEmpty()||d.calle.isEmpty()||d.colorPrincipal.isEmpty())throw new IllegalArgumentException();
                    String lat=f.getOrDefault("lat",""),lng=f.getOrDefault("lng","");
                    d.latitud=lat.isBlank()?null:Double.valueOf(lat);d.longitud=lng.isBlank()?null:Double.valueOf(lng);
                    if((d.latitud==null)!=(d.longitud==null)||(d.latitud!=null&&(!Double.isFinite(d.latitud)||!Double.isFinite(d.longitud)||Math.abs(d.latitud)>90||Math.abs(d.longitud)>180)))throw new IllegalArgumentException();
                    ok=dao.editar(id,d);
                }
                responder(ex,ok?200:404,"application/json; charset=utf-8",ok?"{\"ok\":true}":"{\"mensaje\":\"No existe el perrito\"}");
            }catch(IllegalArgumentException e){responder(ex,400,"application/json; charset=utf-8","{\"mensaje\":\"Datos inválidos\"}");}
            catch(Exception e){e.printStackTrace();responder(ex,500,"application/json; charset=utf-8","{\"mensaje\":\"No se pudo guardar el cambio\"}");}
        }
    }

    /** Devuelve, en JSON, todos los perros registrados (para el mapa y la lista de la pagina). */
    static class ListaPerrosHandler implements HttpHandler {
        private final boolean interno;
        ListaPerrosHandler(boolean interno){this.interno=interno;}
        @Override
        public void handle(HttpExchange ex) throws IOException {
            if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
                responder(ex, 405, "text/plain; charset=utf-8", "Metodo no permitido");
                return;
            }
            if (!interno && !Auth.permitir(ex,"ver")) return;
            try {
                PerroDAO dao = new PerroDAO();
                String json = PerroDAO.aJson(dao.listar());
                responder(ex, 200, "application/json; charset=utf-8", json);
            } catch (Exception e) {
                e.printStackTrace();
                responder(ex, 500, "application/json; charset=utf-8",
                        "{\"ok\":false,\"mensaje\":" + jsonTexto("No se pudo cargar la lista de perros: " + causa(e)) + "}");
            }
        }
    }

    /** Sirve las fotos guardadas en la carpeta de fotos, a partir de /fotos/nombre-de-archivo.jpg */
    static class FotosHandler implements HttpHandler {
        private final File carpeta;

        FotosHandler(String carpetaFotos) {
            this.carpeta = new File(carpetaFotos).getAbsoluteFile();
        }

        @Override
        public void handle(HttpExchange ex) throws IOException {
            if (!Auth.permitir(ex,"ver")) return;
            String uri = ex.getRequestURI().getPath(); // /fotos/nombre.jpg
            String nombreArchivo = uri.substring(uri.lastIndexOf('/') + 1);
            // Evita que pidan archivos fuera de la carpeta de fotos (path traversal)
            nombreArchivo = nombreArchivo.replace("..", "").replace("/", "").replace("\\", "");

            File archivo = new File(carpeta, nombreArchivo);
            if (!archivo.exists() || archivo.isDirectory()) {
                responder(ex, 404, "text/plain; charset=utf-8", "Foto no encontrada");
                return;
            }

            String tipo = "image/jpeg";
            String lower = nombreArchivo.toLowerCase();
            if (lower.endsWith(".png")) tipo = "image/png";
            else if (lower.endsWith(".webp")) tipo = "image/webp";
            else if (lower.endsWith(".gif")) tipo = "image/gif";

            byte[] datos = Files.readAllBytes(archivo.toPath());
            ex.getResponseHeaders().set("Content-Type", tipo);
            ex.sendResponseHeaders(200, datos.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(datos);
            }
        }
    }

    /**
     * P2: GET /api/salud prueba la conexion a Oracle y dice por que falla.
     * Sirve para diagnosticar desde CMD: curl http://localhost:8080/api/salud
     */
    static class SaludHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange ex) throws IOException {
            try (java.sql.Connection con = DBConnection.getConnection();
                 java.sql.Statement st = con.createStatement();
                 java.sql.ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM perro")) {
                rs.next();
                responder(ex, 200, "application/json; charset=utf-8",
                        "{\"ok\":true,\"bd\":\"conectada\",\"perros\":" + rs.getInt(1) + "}");
            } catch (Exception e) {
                e.printStackTrace();
                responder(ex, 503, "application/json; charset=utf-8",
                        "{\"ok\":false,\"error\":" + jsonTexto(causa(e)) + "}");
            }
        }
    }

    /** La causa mas profunda de un error, en una linea (p. ej. "ORA-00942: ..."). */
    private static String causa(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String arriba = mensajeDe(e);
        String fondo = mensajeDe(t);
        return arriba.equals(fondo) ? arriba : arriba + " | " + fondo;
    }

    private static String mensajeDe(Throwable t) {
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        return m.replace("\n", " ").replace("\r", " ").trim();
    }

    private static String jsonTexto(String v) {
        return "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void responder(HttpExchange ex, int codigo, String tipo, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", tipo);
        ex.sendResponseHeaders(codigo, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
