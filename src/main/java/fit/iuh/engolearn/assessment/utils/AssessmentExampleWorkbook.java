package fit.iuh.engolearn.assessment.utils;

import static fit.iuh.engolearn.assessment.utils.AssessmentWorkbook.SHEET_NS;

import fit.iuh.engolearn.assessment.contract.AssessmentSkillCatalog;
import fit.iuh.engolearn.assessment.model.AssessmentPaper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.xml.sax.SAXException;

public final class AssessmentExampleWorkbook {
    private AssessmentExampleWorkbook() {}

    public static byte[] write(byte[] template, AssessmentPaper paper) throws IOException {
        var files = AssessmentWorkbook.open(template);
        var questions = new HashMap<String, String>();
        var units = new HashMap<String, String>();
        for (int index = 0; index < paper.getUnits().size(); index++) {
            var unit = paper.getUnits().get(index);
            int unitRow = index + 2;
            units.put("C" + unitRow, unit.getPassage());
            if (unit.hasAudio()) units.put("D" + unitRow, String.format(Locale.ROOT, "nghe-%02d.wav", index + 1));
            for (var question : unit.getQuestions()) {
                int row = question.getNumber() + 1;
                questions.put("C" + row, question.getLevel());
                questions.put("D" + row, AssessmentSkillCatalog.canonicalCode(question.getSkillCode()));
                questions.put("E" + row, question.getPrompt());
                for (int option = 0; option < 4; option++) {
                    questions.put(
                            String.valueOf((char) ('F' + option)) + row,
                            question.getOptions().get(option));
                }
                questions.put("J" + row, String.valueOf((char) ('A' + question.getCorrectOption())));
                questions.put("K" + row, question.getExplanation());
                questions.put("L" + row, question.getTranscript());
            }
        }
        try {
            replaceCells(files, 1, Map.of("A2", paper.getSeries(), "B2", paper.getName()));
            replaceCells(files, 2, units);
            replaceCells(files, 3, questions);
            replaceCells(
                    files,
                    4,
                    Map.of(
                            "B2",
                                    "Nguồn: " + paper.getSeries() + " phiên bản " + paper.getVersion()
                                            + " đã xuất bản. Đổi MaDe và TenDe để tạo đề mới. AmThuWav có thể để trống.",
                            "B3", "Giữ số phần và loại phần. Thay đoạn đọc và tên WAV tương ứng của đề mới.",
                            "B4",
                                    "Giữ số câu và số phần liên kết. Thay nội dung, đáp án, lời giải và transcript; giữ đúng ma trận.",
                            "B5",
                                    "Chọn 12 WAV khớp tên ở trang Phan; chọn thêm WAV âm thử nếu khai báo trong trang De."));
        } catch (ParserConfigurationException | SAXException | TransformerException failure) {
            throw new IOException("Không tạo được workbook từ đề mẫu.", failure);
        }
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output)) {
            for (var entry : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return output.toByteArray();
    }

    private static void replaceCells(Map<String, byte[]> files, int sheet, Map<String, String> values)
            throws IOException, SAXException, ParserConfigurationException, TransformerException {
        String path = "xl/worksheets/sheet" + sheet + ".xml";
        var document = AssessmentWorkbook.xml(files, path, AssessmentWorkbook.parser());
        for (var cell : AssessmentWorkbook.elements(document, SHEET_NS, "c")) {
            String position = cell.getAttribute("r");
            if (!values.containsKey(position)) continue;
            while (cell.hasChildNodes()) cell.removeChild(cell.getFirstChild());
            cell.setAttribute("t", "inlineStr");
            var inline = document.createElementNS(SHEET_NS, "is");
            var text = document.createElementNS(SHEET_NS, "t");
            text.setAttributeNS(XMLConstants.XML_NS_URI, "xml:space", "preserve");
            text.setTextContent(values.get(position));
            inline.appendChild(text);
            cell.appendChild(inline);
        }
        var output = new ByteArrayOutputStream();
        TransformerFactory.newInstance().newTransformer().transform(new DOMSource(document), new StreamResult(output));
        files.put(path, output.toByteArray());
    }
}
