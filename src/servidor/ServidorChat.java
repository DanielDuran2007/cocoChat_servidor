package servidor;

import conectores.Base_Datos;
import conectores.DatosChat;
import java.awt.GraphicsEnvironment;
import java.io.Console;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import protocolo.Protocolo;
import protocolo.Protocolo.Fila;

/**
 * Abre esta clase en el proyecto servidor y ejecútala una sola vez.
 * MySQL debe estar iniciado. Opciones de entorno COCOCHAT_DB_URL,
 * COCOCHAT_DB_USER y COCOCHAT_DB_PASSWORD cambian los valores locales.
 * En NetBeans también puedes usar argumentos de programa: usuarioMySQL puerto.
 */
public final class ServidorChat {
    private static final String URL_LOCAL = "jdbc:mysql://127.0.0.1:3306/proyecto_3P"
            + "?connectTimeout=5000&socketTimeout=10000";

    // Cada entrada cuenta conexiones abiertas para una cuenta. Si inicia sesión
    // dos veces, sigue en línea hasta que se cierre la última conexión.
    record Presencia(Fila usuario, int conexiones) {}

    public static void main(String[] args) {
        try {
            String usuario = args.length > 0 ? args[0] : entorno("COCOCHAT_DB_USER", "root");
            int puerto = args.length > 1 ? Integer.parseInt(args[1]) : Protocolo.PUERTO;
            if (puerto < 1 || puerto > 65535) throw new IllegalArgumentException("Puerto inválido.");
            String clave = leerClave(usuario);
            if (clave == null) return;

            // Si Connector/J falta, este paso falla antes de escuchar a los clientes.
            Class.forName("com.mysql.cj.jdbc.Driver");
            Base_Datos base = new Base_Datos(entorno("COCOCHAT_DB_URL", URL_LOCAL), usuario, clave);
            base.preparar();
            escuchar(puerto, new DatosChat(base));
        } catch (ClassNotFoundException error) {
            System.err.println("Agrega el JAR de MySQL Connector/J a las bibliotecas del servidor.");
        } catch (Exception error) {
            System.err.println("El servidor no pudo iniciar: " + error.getMessage());
        }
    }

    private static void escuchar(int puerto, DatosChat datos) throws IOException {
        var enLinea = new ConcurrentHashMap<Integer, Presencia>();
        // Máximo simultáneo de 32 conexiones, suficiente para los 11 clientes.
        // Con SynchronousQueue una conexión nueva se atiende de inmediato o se cierra.
        var hilos = new ThreadPoolExecutor(0, 32, 60, TimeUnit.SECONDS, new SynchronousQueue<>());
        try (ServerSocket servidor = new ServerSocket(puerto)) {
            System.out.println("CocoChat listo. Puerto TCP: " + puerto);
            while (true) {
                Socket cliente = servidor.accept();
                try {
                    hilos.execute(new AtenderCliente(cliente, datos, enLinea));
                } catch (RejectedExecutionException lleno) {
                    cliente.close();
                }
            }
        } finally {
            hilos.shutdown();
        }
    }

    private static String leerClave(String usuario) {
        String configurada = System.getenv("COCOCHAT_DB_PASSWORD");
        if (configurada != null) return configurada;
        Console consola = System.console();
        if (consola != null) {
            char[] clave = consola.readPassword("Contraseña MySQL de %s: ", usuario);
            return clave == null ? null : new String(clave);
        }
        if (GraphicsEnvironment.isHeadless()) {
            throw new IllegalArgumentException("Configura COCOCHAT_DB_PASSWORD.");
        }
        JPasswordField campo = new JPasswordField(20);
        int opcion = JOptionPane.showConfirmDialog(null,
                new Object[]{"Contraseña MySQL de " + usuario, campo},
                "Servidor CocoChat", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        return opcion == JOptionPane.OK_OPTION ? new String(campo.getPassword()) : null;
    }

    private static String entorno(String nombre, String valorPredeterminado) {
        return System.getenv().getOrDefault(nombre, valorPredeterminado);
    }
}
