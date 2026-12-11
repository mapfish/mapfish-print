package org.mapfish.print.processor.jasper;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.sf.jasperreports.engine.JREmptyDataSource;
import net.sf.jasperreports.engine.JRPrintText;
import net.sf.jasperreports.engine.JasperCompileManager;
import net.sf.jasperreports.engine.JasperFillManager;
import net.sf.jasperreports.engine.JasperPrint;
import net.sf.jasperreports.engine.JasperReport;
import org.junit.Test;

/**
 * Users may provide report templates written with {@code language="groovy"}. Ensures the Groovy
 * runtime needed by JasperReports to compile them stays on the classpath.
 */
public class GroovyReportLanguageTest {

    private static final String GROOVY_REPORT =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<jasperReport xmlns=\"http://jasperreports.sourceforge.net/jasperreports\""
            + " xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\""
            + " xsi:schemaLocation=\"http://jasperreports.sourceforge.net/jasperreports"
            + " http://jasperreports.sourceforge.net/xsd/jasperreport.xsd\""
            + " name=\"groovy\" language=\"groovy\" pageWidth=\"200\" pageHeight=\"100\""
            + " columnWidth=\"200\" leftMargin=\"0\" rightMargin=\"0\" topMargin=\"0\""
            + " bottomMargin=\"0\">\n"
            + "  <parameter name=\"names\" class=\"java.util.List\"/>\n"
            + "  <title>\n"
            + "    <band height=\"20\">\n"
            + "      <textField>\n"
            + "        <reportElement x=\"0\" y=\"0\" width=\"200\" height=\"20\"/>\n"
            // Groovy-only syntax: closure, GString and implicit 'it'
            + "        <textFieldExpression><![CDATA[$P{names}.collect { \"<${it}>\" }.join(',')]]>"
            + "</textFieldExpression>\n"
            + "      </textField>\n"
            + "    </band>\n"
            + "  </title>\n"
            + "</jasperReport>\n";

    @Test
    public void testGroovyLanguageReportCompilesAndFills() throws Exception {
        JasperReport report =
            JasperCompileManager.compileReport(
                new ByteArrayInputStream(GROOVY_REPORT.getBytes(StandardCharsets.UTF_8)));

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("names", Arrays.asList("a", "b"));
        JasperPrint print = JasperFillManager.fillReport(report, parameters, new JREmptyDataSource(1));

        JRPrintText text = (JRPrintText) print.getPages().get(0).getElements().get(0);
        assertEquals("<a>,<b>", text.getFullText());
    }
}
