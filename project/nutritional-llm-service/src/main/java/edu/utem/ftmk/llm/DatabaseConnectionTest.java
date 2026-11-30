package edu.utem.ftmk.llm;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * DatabaseConnectionTest is a simple verification runner that confirms
 * Java can connect to the MasakGramPrompt MySQL database and read the
 * seeded reference tables (llm_model, prompt_technique).
 *
 * How to run:
 *  1. Make sure MySQL is running and the masakgramprompt database has
 *     been created and seeded (create_tables.sql then seed_data.sql).
 *  2. Update the USERNAME/PASSWORD in DatabaseConnection.java to match
 *     your MySQL setup.
 *  3. Right-click this file in Eclipse -> Run As -> Java Application.
 *
 * Expected output:
 *  "Connected to database successfully!" followed by the 4 rows from
 *  the llm_model table and the 4 rows from the prompt_technique table.
 */
public class DatabaseConnectionTest {

    public static void main(String[] args) {
        // try-with-resources ensures the connection is closed automatically
        try (Connection conn = DatabaseConnection.getConnection()) {

            System.out.println("Connected to database successfully!");

            // Verify the llm_model reference table was seeded correctly
            System.out.println("\n--- llm_model table ---");
            printTable(conn, "SELECT model_id, model_name FROM llm_model");

            // Verify the prompt_technique reference table was seeded correctly
            System.out.println("\n--- prompt_technique table ---");
            printTable(conn, "SELECT technique_id, technique_name FROM prompt_technique");

        } catch (Exception e) {
            // Common causes: MySQL not running, wrong username/password,
            // database "masakgramprompt" does not exist yet
            System.out.println("Connection FAILED: " + e.getMessage());
        }
    }

    /**
     * Runs the given SELECT query and prints each row's two columns
     * to the console.
     *
     * @param conn  an open database connection
     * @param query a SELECT statement returning exactly two columns
     */
    private static void printTable(Connection conn, String query) throws Exception {
        try (PreparedStatement stmt = conn.prepareStatement(query);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                System.out.println(rs.getInt(1) + " | " + rs.getString(2));
            }
        }
    }
}
