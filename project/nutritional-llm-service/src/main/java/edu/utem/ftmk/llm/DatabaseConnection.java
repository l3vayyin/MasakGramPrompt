package edu.utem.ftmk.llm;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * DatabaseConnection provides a simple, reusable way to connect to the
 * MasakGramPrompt MySQL database.
 *
 * This class follows the JDBC (Java Database Connectivity) standard.
 * Other classes (e.g. classes that store experiment results) can call
 * DatabaseConnection.getConnection() to obtain a live connection to MySQL.
 *
 * IMPORTANT: Update the constants below to match your local MySQL setup
 * (especially USERNAME and PASSWORD, and HOST if your server is on a
 * different machine).
 */
public class DatabaseConnection {

    /** Hostname or IP address of the machine running MySQL.
     *  Use "localhost" if MySQL is running on this same computer.
     *  If your group decides on a shared server machine, change this to
     *  that machine's IP address (e.g. "192.168.1.10"). */
    private static final String HOST = "localhost";

    /** Default MySQL port. Usually does not need to change. */
    private static final String PORT = "3306";

    /** Name of the database created in Step A of the progress plan. */
    private static final String DATABASE = "masakgramprompt";

    /** Full JDBC connection URL, built from the values above. */
    private static final String URL =
            "jdbc:mysql://" + HOST + ":" + PORT + "/" + DATABASE
                    + "?useSSL=false&serverTimezone=UTC";

    /** MySQL username. "root" is the default for local installs. */
    private static final String USERNAME = "root";

    /** MySQL password. CHANGE THIS to your own MySQL root password. */
    private static final String PASSWORD = "";

    /**
     * Opens and returns a new connection to the MySQL database.
     * The caller is responsible for closing this connection
     * (use try-with-resources, see DatabaseConnectionTest for an example).
     *
     * @return an open Connection to the masakgramprompt database
     * @throws SQLException if the connection cannot be established
     *         (e.g. wrong credentials, MySQL not running, database missing)
     */
    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(URL, USERNAME, PASSWORD);
    }
}
