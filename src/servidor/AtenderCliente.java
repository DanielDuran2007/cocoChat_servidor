package servidor;

import conectores.DatosChat;
import java.io.*;
import java.net.Socket;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentMap;
import protocolo.Protocolo;
import protocolo.Protocolo.Fila;
import protocolo.Protocolo.Peticion;
import protocolo.Protocolo.Respuesta;
import servidor.ServidorChat.Presencia;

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
                try {
                    datos.registrarCierre(usuario.id());
                } catch (SQLException error) {
                    System.err.println("No se pudo registrar el cierre de sesión.");
                }
            }
        }
    }

    private Respuesta procesar(Peticion peticion) {
        try {
            if (peticion.accion().equals("REGISTRAR")) return registrar(peticion);
            if (peticion.accion().equals("LOGIN")) return iniciarSesion(peticion);
            if (peticion.accion().equals("RECUPERAR_VERIFICAR")) return recuperar(peticion, false);
            if (peticion.accion().equals("RECUPERAR_CAMBIAR")) return recuperar(peticion, true);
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
            System.err.println("Restricción SQL en " + peticion.accion() + ": " + error.getErrorCode());
            return Respuesta.error("La operación ya no se puede realizar. Actualiza la lista.");
        } catch (SQLException | java.security.GeneralSecurityException error) {
            System.err.println("Error en " + peticion.accion() + ": " + error.getClass().getSimpleName());
            return Respuesta.error("El servidor no pudo completar esta operación.");
        }
    }

    private Respuesta registrar(Peticion p) throws SQLException, java.security.GeneralSecurityException {
        if (usuario != null) return Respuesta.error("Ya hay una sesión abierta.");
        int cantidad = p.campos().size();
        if (cantidad != 4 && cantidad != 6) {
            return Respuesta.error("REGISTRAR requiere nombre, apellidos, correo y contraseña.");
        }
        String nombre = texto(p.campo(0), 100, false);
        String apellidos = texto(p.campo(1), 100, false);
        // Las versiones anteriores enviaban dos campos al final. Se ignoran.
        datos.registrar(nombre, apellidos, correo(p.campo(2)), clave(p.campo(3), 8));
        return Respuesta.ok("Cuenta creada. Ahora puedes iniciar sesión.");
    }

    private Respuesta recuperar(Peticion p, boolean cambiar)
            throws SQLException, java.security.GeneralSecurityException {
        if (p.campos().size() != (cambiar ? 4 : 3)) {
            return Respuesta.error("Faltan datos de recuperación.");
        }
        String direccion = correo(p.campo(0));
        String nombre = texto(p.campo(1), 100, false);
        String apellidos = texto(p.campo(2), 100, false);
        String rechazo = "Los datos no permiten recuperar la cuenta. Revísalos e inténtalo de nuevo.";
        if (cambiar) {
            return cambio(datos.recuperarContrasena(direccion, nombre, apellidos, clave(p.campo(3), 8)),
                    "Contraseña actualizada. Ya puedes iniciar sesión.", rechazo);
        }
        return cambio(datos.verificarRecuperacion(direccion, nombre, apellidos),
                "Datos correctos. Escribe tu nueva contraseña.", rechazo);
    }

    private Respuesta iniciarSesion(Peticion p) throws SQLException, java.security.GeneralSecurityException {
        if (usuario != null) return Respuesta.error("Ya hay una sesión abierta.");
        usuario = datos.autenticar(correo(p.campo(0)), clave(p.campo(1), 1));
        if (usuario == null) return Respuesta.error("Correo o contraseña incorrectos.");

        enLinea.compute(usuario.id(), (id, anterior) ->
                new Presencia(usuario, anterior == null ? 1 : anterior.conexiones() + 1));
        System.out.printf("Usuario conectado (ID %d): %s%n", usuario.id(),
                usuario.titulo().replaceAll("\\p{Cntrl}", " "));
        return Respuesta.ok("Sesión iniciada.", List.of(usuario));
    }

    // Los nombres de estas acciones se usan también en las vistas del cliente.
    // Las acciones de consulta devuelven filas. Las demás devuelven un aviso.
    private Respuesta accionConSesion(Peticion p)
            throws SQLException, java.security.GeneralSecurityException {
        int id = usuario.id();
        return switch (p.accion()) {
            case "BUSCAR" -> Respuesta.ok("", datos.buscarUsuarios(id, texto(p.campo(0), 254, false)));
            case "EN_LINEA" -> Respuesta.ok("", usuariosEnLinea(id, Set.of()));
            case "CANDIDATOS_AMISTAD" -> Respuesta.ok("", usuariosEnLinea(id, datos.contactosOConSolicitud(id)));
            case "VISOR" -> Respuesta.ok("", datos.actividad());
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
                if (p.campos().size() < 4) {
                    yield Respuesta.error("Indica el nombre y dos o más invitados.");
                }
                var invitados = new ArrayList<Integer>();
                // Se conserva el segundo campo del protocolo anterior, pero se ignora.
                for (int i = 2; i < p.campos().size(); i++) invitados.add(p.id(i));
                Fila grupo = datos.crearGrupo(id, texto(p.campo(0), 80, false), invitados);
                yield Respuesta.ok("Grupo creado.", List.of(grupo));
            }
            case "MIEMBROS" -> Respuesta.ok("", datos.miembros(id, p.id(0)));
            case "INVITAR_GRUPO", "AGREGAR_MIEMBRO" -> cambio(datos.invitarGrupo(id, p.id(0), p.id(1)),
                    "Invitación enviada.", "El usuario ya es miembro, está invitado o no puedes invitarlo.");
            case "INVITACIONES_GRUPO" -> Respuesta.ok("", datos.invitacionesGrupo(id));
            case "ACEPTAR_INVITACION_GRUPO" -> cambio(datos.responderInvitacion(id, p.id(0), true),
                    "Invitación aceptada.", "Esta invitación ya no está pendiente.");
            case "RECHAZAR_INVITACION_GRUPO" -> cambio(datos.responderInvitacion(id, p.id(0), false),
                    "Invitación rechazada.", "Esta invitación ya no está pendiente.");
            case "CANCELAR_INVITACION_GRUPO" -> cambio(datos.cancelarInvitacion(id, p.id(0), p.id(1)),
                    "Invitación cancelada.", "La invitación ya no está pendiente o no puedes cancelarla.");
            case "SALIR_GRUPO" -> cambio(datos.salirGrupo(id, p.id(0)),
                    "Saliste del grupo.", "Solo los miembros que no son administradores pueden salir.");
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

    private List<Fila> usuariosEnLinea(int usuario, Set<Integer> excluidos) {
        return enLinea.values().stream()
                .map(Presencia::usuario)
                .filter(fila -> fila.id() != usuario && !excluidos.contains(fila.id()))
                .sorted(Comparator.comparing(Fila::titulo).thenComparingInt(Fila::id))
                .limit(Protocolo.MAX_FILAS)
                .toList();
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
        if (!limpio.matches("[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+")) {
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
