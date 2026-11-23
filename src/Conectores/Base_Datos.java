package conectores;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * JDBC traduce las operaciones de este programa a una conexión con MySQL.
 * Agrega MySQL Connector/J a Libraries únicamente en el proyecto servidor.
 */
public final class Base_Datos {
    private final String url;
    private final String usuario;
    private final String contrasena;

    public Base_Datos(String url, String usuario, String contrasena) {
        this.url = url;
        this.usuario = usuario;
        this.contrasena = contrasena;
    }

    // Cada operación abre y cierra su propia conexión. Así dos hilos no
    // comparten una Connection ni pueden interferir en la transacción del otro.
    public Connection abrir() throws SQLException {
        return DriverManager.getConnection(url, usuario, contrasena);
    }

    /**
     * Se ejecuta antes de aceptar clientes. Conserva los nombres principales
     * del proyecto original y prepara un esquema nuevo sin un archivo SQL extra.
     */
    public void preparar() throws SQLException {
        try (Connection conexion = abrir(); Statement sql = conexion.createStatement()) {
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS Usuarios (
                    UsuarioID INT PRIMARY KEY AUTO_INCREMENT,
                    Nombre VARCHAR(80) NOT NULL,
                    Apellido VARCHAR(80) NOT NULL,
                    Telefono VARCHAR(30) NOT NULL DEFAULT '',
                    Genero VARCHAR(16) NOT NULL DEFAULT '',
                    Email VARCHAR(254) NOT NULL UNIQUE,
                    Password VARCHAR(255) NOT NULL,
                    FechaRegistro DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                """);
            // Una fila PENDIENTE conserva su dirección. Una amistad aceptada
            // se consulta desde cualquiera de los dos lados con la misma fila.
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS Contactos (
                    UsuarioID INT NOT NULL,
                    ContactoUsuarioID INT NOT NULL,
                    Estado VARCHAR(12) NOT NULL,
                    MenorID INT GENERATED ALWAYS AS (LEAST(UsuarioID, ContactoUsuarioID)) STORED,
                    MayorID INT GENERATED ALWAYS AS (GREATEST(UsuarioID, ContactoUsuarioID)) STORED,
                    PRIMARY KEY (UsuarioID, ContactoUsuarioID),
                    UNIQUE KEY uk_pareja (MenorID, MayorID),
                    FOREIGN KEY (UsuarioID) REFERENCES Usuarios(UsuarioID),
                    FOREIGN KEY (ContactoUsuarioID) REFERENCES Usuarios(UsuarioID)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS Grupos (
                    GrupoID INT PRIMARY KEY AUTO_INCREMENT,
                    Nombre VARCHAR(80) NOT NULL,
                    Descripcion VARCHAR(250) NOT NULL,
                    EsGlobal BOOLEAN NOT NULL DEFAULT FALSE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS MiembrosGrupo (
                    GrupoID INT NOT NULL,
                    UsuarioID INT NOT NULL,
                    EsAdministrador BOOLEAN NOT NULL DEFAULT FALSE,
                    PRIMARY KEY (GrupoID, UsuarioID),
                    FOREIGN KEY (GrupoID) REFERENCES Grupos(GrupoID) ON DELETE CASCADE,
                    FOREIGN KEY (UsuarioID) REFERENCES Usuarios(UsuarioID)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS MensajesIndividuales (
                    MensajeID INT PRIMARY KEY AUTO_INCREMENT,
                    RemitenteID INT NOT NULL,
                    DestinatarioID INT NOT NULL,
                    Contenido VARCHAR(1000) NOT NULL,
                    FechaEnvio DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    INDEX idx_privado (RemitenteID, DestinatarioID, MensajeID),
                    FOREIGN KEY (RemitenteID) REFERENCES Usuarios(UsuarioID),
                    FOREIGN KEY (DestinatarioID) REFERENCES Usuarios(UsuarioID)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS MensajesGrupo (
                    MensajeID INT PRIMARY KEY AUTO_INCREMENT,
                    GrupoID INT NOT NULL,
                    RemitenteID INT NOT NULL,
                    Contenido VARCHAR(1000) NOT NULL,
                    FechaEnvio DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    INDEX idx_grupo (GrupoID, MensajeID),
                    FOREIGN KEY (GrupoID) REFERENCES Grupos(GrupoID) ON DELETE CASCADE,
                    FOREIGN KEY (RemitenteID) REFERENCES Usuarios(UsuarioID)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
            sql.executeUpdate("""
                INSERT INTO Grupos (Nombre, Descripcion, EsGlobal)
                SELECT 'Global', 'Conversación general', TRUE
                WHERE NOT EXISTS (SELECT 1 FROM Grupos WHERE EsGlobal = TRUE)
                """);
        }
    }
}
