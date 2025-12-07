package LectorXML;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

public class LectorXML {

    //Datos de acceso a la BBDD en MySQL
    private static final String DB_URL = "jdbc:mysql://localhost:3306/adjudicaciones_db";
    private static final String USER = "root";
    private static final String PASS = "12345";

    //Rutas de archivos
    private static final String INPUT_XML_PATH = "contratos-adjudicados-jun-25.xml";
    private static final String OUTPUT_XML_PATH = "contratos_sin_tipo.xml";

    //Consulta de inserción
    private static final String INSERT_SQL = "INSERT INTO contratos_menores (" +
            "cpv, objeto, importe_adjudicacion, fecha_adjudicacion, organo_contratacion, " +
            "nif_adjudicatario, nombre_adjudicatario, tipo_contrato) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    public static void main(String[] args) {
        try {
            //Carga el driver JDBC
            Class.forName("com.mysql.cj.jdbc.Driver");
            System.out.println("Driver JDBC cargado");

            //Intentamos obtener la conexión ysi falla lanza una excepción
            try (Connection connection = DriverManager.getConnection(DB_URL, USER, PASS);
                 PreparedStatement pstmt = connection.prepareStatement(INSERT_SQL)) {

                System.out.println("Conexión a MySQL establecida.");

                //Crear/verificar la tabla
                crearTablaSiNoExiste(connection);

                //Lectura del XML
                DocumentBuilderFactory dbFactory = DocumentBuilderFactory.newInstance();
                DocumentBuilder dBuilder = dbFactory.newDocumentBuilder();
                File inputFile = new File(INPUT_XML_PATH);

                if (!inputFile.exists()) {
                    System.err.println("Error: No se encontró el archivo de entrada XML: " + INPUT_XML_PATH);
                    return;
                }

                Document docEntrada = dBuilder.parse(inputFile);
                docEntrada.getDocumentElement().normalize();

                //Preparamos el  XML de salida
                Document docSalida = dBuilder.newDocument();
                Element rootSalida = docSalida.createElement("contratos_procesados");
                docSalida.appendChild(rootSalida);

                //Obtenemos las filas
                NodeList listaFilas = docEntrada.getElementsByTagName("Row");

                //Empezamos desde el índice 1 para ignorar la fila de encabezados
                int startRowIndex = 1;
                int filasProcesadas = 0;

                //recorrido, inserción y creación del XML de salida
                for (int i = startRowIndex; i < listaFilas.getLength(); i++) {
                    Node nodoFila = listaFilas.item(i);

                    if (nodoFila.getNodeType() == Node.ELEMENT_NODE) {
                        Element filaElement = (Element) nodoFila;
                        NodeList listaCeldas = filaElement.getElementsByTagName("Cell");

                        //Si no hay suficientes columnas, ignoramos la fila
                        if (listaCeldas.getLength() >= 8) {

                            //Extracción de valores de las celdas
                            String cpv = obtenerValorCelda(listaCeldas.item(0));
                            String objeto = obtenerValorCelda(listaCeldas.item(1));
                            String importeStr = obtenerValorCelda(listaCeldas.item(2));
                            String fecha = obtenerValorCelda(listaCeldas.item(3));
                            String organo = obtenerValorCelda(listaCeldas.item(4));
                            String nif = obtenerValorCelda(listaCeldas.item(5));
                            String nombre = obtenerValorCelda(listaCeldas.item(6));
                            String tipo = obtenerValorCelda(listaCeldas.item(7));

                            //Conversión de Importe
                            double importe = 0.0;
                            try {
                                importe = Double.parseDouble(importeStr.replace(",", ".").trim());
                            } catch (NumberFormatException e) { /* Dejamos importe en 0.0 */ }

                            //Insertamos en la BBDD
                            pstmt.setString(1, cpv);
                            pstmt.setString(2, objeto);
                            pstmt.setDouble(3, importe);
                            pstmt.setString(4, fecha);
                            pstmt.setString(5, organo);
                            pstmt.setString(6, nif);
                            pstmt.setString(7, nombre);
                            pstmt.setString(8, tipo);
                            pstmt.addBatch();

                            //XML de salida
                            Element nuevoContrato = docSalida.createElement("contrato");
                            rootSalida.appendChild(nuevoContrato);

                            crearNodo(docSalida, nuevoContrato, "CPV", cpv);
                            crearNodo(docSalida, nuevoContrato, "OBJETO", objeto);
                            crearNodo(docSalida, nuevoContrato, "IMPORTE_ADJUDICACION", importeStr);
                            crearNodo(docSalida, nuevoContrato, "FECHA_ADJUDICACION", fecha);
                            crearNodo(docSalida, nuevoContrato, "ORGANO_DE_CONTRATACION", organo);
                            crearNodo(docSalida, nuevoContrato, "NIF_ADJUDICATARIO", nif);
                            crearNodo(docSalida, nuevoContrato, "NOMBRE_ADJUDICATARIO", nombre);

                            filasProcesadas++;
                        }
                    }
                }

                //Ejecutamos todas las inserciones
                pstmt.executeBatch();
                System.out.println("Se procesaron " + filasProcesadas + " contratos");
                System.out.println("Datos insertados en MySQL y XML de salida preparado");

                //Escritura del XML de salida
                TransformerFactory transformerFactory = TransformerFactory.newInstance();
                Transformer transformer = transformerFactory.newTransformer();
                transformer.setOutputProperty(OutputKeys.INDENT, "yes");
                transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "4");

                DOMSource source = new DOMSource(docSalida);
                StreamResult result = new StreamResult(new File(OUTPUT_XML_PATH));

                transformer.transform(source, result);

                System.out.println("\n--- PROCESO FINALIZADO ---");
                System.out.println("Se ha generado el nuevo XML sin TIPO_DE_CONTRATO en: " + OUTPUT_XML_PATH);

            } catch (SQLException se) {
                System.err.println("Error de base de datos");
                se.printStackTrace();
            }

        } catch (Exception e) {
            System.err.println("Ocurrió un error inesperado");
            e.printStackTrace();
        }
    }

    /**
     * Crea la tabla 'contratos_menores' si no existe
     */
    private static void crearTablaSiNoExiste(Connection connection) {
        String sql = "CREATE TABLE IF NOT EXISTS contratos_menores (" +
                "id INT AUTO_INCREMENT PRIMARY KEY," +
                "cpv VARCHAR(50)," +
                "objeto VARCHAR(500)," +
                "importe_adjudicacion DECIMAL(15, 2)," +
                "fecha_adjudicacion VARCHAR(100)," +
                "organo_contratacion VARCHAR(255)," +
                "nif_adjudicatario VARCHAR(50)," +
                "nombre_adjudicatario VARCHAR(255)," +
                "tipo_contrato VARCHAR(100))";

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
            System.out.println("Tabla 'contratos_menores' creada/verificada en adjudicaciones_db");
        } catch (SQLException e) {
            System.err.println("Error al crear la tabla");
            e.printStackTrace();
        }
    }

    /**
     *Función para extraer el valor de la etiqueta <Data> dentro de una <Cell> en el XML de Excel
     */
    private static String obtenerValorCelda(Node celdaNode) {
        if (celdaNode.getNodeType() == Node.ELEMENT_NODE) {
            Element celdaElement = (Element) celdaNode;
            //Buscamos el nodo Data que contiene el valor real
            NodeList dataList = celdaElement.getElementsByTagName("Data");
            if (dataList.getLength() > 0) {
                Node dataNode = dataList.item(0);
                if (dataNode.getChildNodes().getLength() > 0) {
                    return dataNode.getChildNodes().item(0).getNodeValue();
                }
            }
        }
        return "";
    }

    /**
     * Función para crear y añadir un nodo simple al XML de salida
     */
    private static void crearNodo(Document doc, Element padre, String nombreEtiqueta, String valor) {
        Element nodo = doc.createElement(nombreEtiqueta);
        String texto = (valor != null) ? valor : "";
        nodo.appendChild(doc.createTextNode(texto));
        padre.appendChild(nodo);
    }
}