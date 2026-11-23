package cocochat_servidor;

import conectores.DatosChat;
import java.io.*;
import java.net.Socket;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentMap;
import protocolo.Protocolo;
import protocolo.Protocolo.Fila;
import protocolo.Protocolo.Peticion;
import protocolo.Protocolo.Respuesta;
import cocochat_servidor.Cocochat_servidor.Presencia;

/**
 * Una instancia por conexión. Cada cliente tiene su propio usuario de sesión.
 * El cliente envía el destino de un mensaje. El servidor obtiene el autor
 * de esta sesión y nunca lo toma de un campo enviado por el cliente.
 */
final class AtenderCliente implements Runnable {
    private final Socket socket;
    private final DatosChat datos;
    private final ConcurrentMap<Integer, Presencia> enLinea;
    private Fila usuario;

    AtenderCliente(Socket socket, DatosChat datos, ConcurrentMap<Integer, Presencia> enLinea) {
        this.socket = socket;
        this.datos = datos;
        this.enLinea = enLinea;
    }

    @Override
    public void run() {
        try (socket;
             var entrada = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
             var salida = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()))) {
            socket.setSoTimeout(120_000);
            socket.setTcpNoDelay(true);
            while (true) {
                Peticion peticion = Protocolo.leerPeticion(entrada);
                Protocolo.escribirRespuesta(salida, procesar(peticion));
            }
        } catch (EOFException fin) {
            // Al cerrar el programa del cliente, se termina su flujo de entrada.
        } catch (IOException error) {
            System.out.println("Conexión de cliente terminada: " + error.getMessage());
        } finally {
            if (usuario != null) {
                enLinea.computeIfPresent(usuario.id(), (id, presencia) -> presencia.conexiones() == 1
                        ? null : new Presencia(presencia.usuario(), presencia.conexiones() - 1));
            }
        }
    }

    private Respuesta procesar(Peticion peticion) {
        try {
            if (peticion.accion().equals("REGISTRAR")) return registrar(peticion);
            if (peticion.accion().equals("LOGIN")) return iniciarSesion(peticion);
            if (usuario == null) return Respuesta.error("Inicia sesión para continuar.");
            return accionConSesion(peticion);
        } catch (IndexOutOfBoundsException | NumberFormatException error) {
            return Respuesta.error("Faltan datos o hay un identificador inválido.");
        } catch (IllegalArgumentException error) {
            return Respuesta.error(error.getMessage());
        } catch (SQLIntegrityConstraintViolationException error) {
            if (peticion.accion().equals("REGISTRAR") && error.getErrorCode() == 1062) {
                return Respuesta.error("Este correo ya está registrado.");
            }
            System.err.println("Restricción MySQL en " + peticion.accion() + ": " + error.getErrorCode());
            return Respuesta.error("La operación ya no se puede realizar. Actualiza la lista.");
        } catch (SQLException | java.security.GeneralSecurityException error) {
            System.err.println("Error en " + peticion.accion() + ": " + error.getClass().getSimpleName());
            return Respuesta.error("El servidor no pudo completar esta operación.");
        }
    }

    private Respuesta registrar(Peticion p) throws SQLException, java.security.GeneralSecurityException {
        if (usuario != null) return Respuesta.error("Ya hay una sesión abierta.");
        String nombre = texto(p.campo(0), 80, false);
        String apellido = texto(p.campo(1), 80, false);
        String correo = correo(p.campo(2));
        // El formulario conserva el teléfono y el género como datos opcionales.
        String telefono = texto(p.campo(4), 30, true);
        String genero = texto(p.campo(5), 16, true);
        if (!List.of("", "Masculino", "Femenino", "Otro").contains(genero)) {
            return Respuesta.error("Selecciona una opción válida de género.");
        }
        datos.registrar(nombre, apellido, correo, clave(p.campo(3), 8), telefono, genero);
        return Respuesta.ok("Cuenta creada. Ahora puedes iniciar sesión.");
    }

    private Respuesta iniciarSesion(Peticion p) throws SQLException, java.security.GeneralSecurityException {
        if (usuario != null) return Respuesta.error("Ya hay una sesión abierta.");
        usuario = datos.autenticar(correo(p.campo(0)), clave(p.campo(1), 1));
        if (usuario == null) return Respuesta.error("Correo o contraseña incorrectos.");

        enLinea.compute(usuario.id(), (id, anterior) ->
                new Presencia(usuario, anterior == null ? 1 : anterior.conexiones() + 1));
        return Respuesta.ok("Sesión iniciada.", List.of(usuario));
    }

    // Los nombres de estas acciones se usan también en las vistas del cliente.
    // Las acciones de consulta devuelven filas. Las demás devuelven un aviso.
    private Respuesta accionConSesion(Peticion p)
            throws SQLException, java.security.GeneralSecurityException {
        int id = usuario.id();
        return switch (p.accion()) {
            case "BUSCAR" -> Respuesta.ok("", datos.buscarUsuarios(id, texto(p.campo(0), 254, false)));
            case "EN_LINEA" -> Respuesta.ok("", enLinea.values().stream()
                    .map(Presencia::usuario).filter(fila -> fila.id() != id)
                    .sorted(Comparator.comparing(Fila::titulo)).toList());
            case "AMIGOS" -> Respuesta.ok("", datos.amigos(id));
            case "SOLICITUDES" -> Respuesta.ok("", datos.solicitudes(id));
            case "SOLICITAR" -> cambio(datos.solicitar(id, p.id(0)),
                    "Solicitud enviada.", "La solicitud o amistad ya existe, o el usuario no es válido.");
            case "ACEPTAR" -> cambio(datos.responderSolicitud(id, p.id(0), true),
                    "Solicitud aceptada.", "Esta solicitud ya no está pendiente.");
            case "RECHAZAR" -> cambio(datos.responderSolicitud(id, p.id(0), false),
                    "Solicitud rechazada.", "Esta solicitud ya no está pendiente.");
            case "ELIMINAR_AMIGO" -> cambio(datos.eliminarAmigo(id, p.id(0)),
                    "Amistad eliminada.", "El usuario ya no aparece entre tus amigos.");
            case "GRUPOS" -> Respuesta.ok("", datos.grupos(id));
            case "CREAR_GRUPO" -> {
                datos.crearGrupo(id, texto(p.campo(0), 80, false), texto(p.campo(1), 250, true));
                yield Respuesta.ok("Grupo creado.");
            }
            case "MIEMBROS" -> Respuesta.ok("", datos.miembros(id, p.id(0)));
            case "AGREGAR_MIEMBRO" -> cambio(datos.agregarMiembro(id, p.id(0), p.id(1)),
                    "Miembro agregado.", "Solo el administrador puede añadir amigos que aún no sean miembros.");
            case "SALIR_GRUPO" -> cambio(datos.salirGrupo(id, p.id(0)),
                    "Saliste del grupo.", "El administrador y los usuarios del grupo Global no pueden salir.");
            case "ELIMINAR_GRUPO" -> cambio(datos.eliminarGrupo(id, p.id(0)),
                    "Grupo eliminado.", "Solo el administrador puede eliminar su grupo.");
            case "HISTORIAL_PRIVADO" -> Respuesta.ok("", datos.historialPrivado(id, p.id(0)));
            case "HISTORIAL_GRUPO" -> Respuesta.ok("", datos.historialGrupo(id, p.id(0)));
            case "ENVIAR_PRIVADO" -> cambio(datos.enviarPrivado(id, p.id(0),
                    texto(p.campo(1), Protocolo.MAX_MENSAJE, false)),
                    "Mensaje guardado.", "No se encontró el destinatario.");
            case "ENVIAR_GRUPO" -> cambio(datos.enviarGrupo(id, p.id(0),
                    texto(p.campo(1), Protocolo.MAX_MENSAJE, false)),
                    "Mensaje guardado.", "No tienes acceso a este grupo.");
            case "CAMBIAR_CLAVE" -> cambio(datos.cambiarContrasena(usuario,
                    clave(p.campo(0), 1), clave(p.campo(1), 8)),
                    "Contraseña actualizada.", "No se pudo confirmar la contraseña actual.");
            default -> Respuesta.error("Acción desconocida.");
        };
    }

    private Respuesta cambio(boolean realizado, String exito, String fallo) {
        return realizado ? Respuesta.ok(exito) : Respuesta.error(fallo);
    }

    private String texto(String valor, int limite, boolean admiteVacio) {
        String limpio = valor.strip();
        if ((!admiteVacio && limpio.isEmpty()) || limpio.length() > limite) {
            throw new IllegalArgumentException("Revisa los campos. Límite de este campo: " + limite + ".");
        }
        return limpio;
    }

    private String correo(String valor) {
        String limpio = texto(valor, 254, false).toLowerCase(Locale.ROOT);
        if (!limpio.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new IllegalArgumentException("Escribe un correo válido.");
        }
        return limpio;
    }

    private String clave(String valor, int minimo) {
        // Conservamos los espacios que la persona escribió en su contraseña.
        if (valor.length() < minimo || valor.length() > 128) {
            throw new IllegalArgumentException("La contraseña debe tener de " + minimo + " a 128 caracteres.");
        }
        return valor;
    }
}
