package ph.luxestay.api.service;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ph.luxestay.api.service.NotFoundException;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Service
public class ReceiptService {
    private final JdbcTemplate jdbc;
    public ReceiptService(JdbcTemplate jdbc){this.jdbc=jdbc;}

    @Transactional(readOnly=true)
    public byte[] receipt(UUID userId,String reference){
        var rows=jdbc.query("select b.reference,b.guest_name,b.room_name_snapshot,b.check_in,b.check_out,b.total_amount as room_total,p.amount as paid_total,b.status,p.status as payment_status,coalesce((select sum(r.amount) from refund r where r.booking_id=b.id and r.status='SUCCEEDED'),0) as refunded from booking b join booking_payment p on p.booking_id=b.id where b.reference=? and b.customer_user_id=?",(rs,n)->new Receipt(rs.getString("reference"),rs.getString("guest_name"),rs.getString("room_name_snapshot"),rs.getObject("check_in",LocalDate.class),rs.getObject("check_out",LocalDate.class),rs.getBigDecimal("room_total"),rs.getBigDecimal("paid_total"),rs.getString("status"),rs.getString("payment_status"),rs.getBigDecimal("refunded")),reference,userId);
        if(rows.isEmpty())throw new NotFoundException("RECEIPT_NOT_FOUND","Receipt could not be found.");
        Receipt receipt=rows.get(0);
        try(PDDocument doc=new PDDocument();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            PDPage page=new PDPage();doc.addPage(page);
            try(PDPageContentStream stream=new PDPageContentStream(doc,page)){
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD),22,64,730,"LuxeStay | Cebu");
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),10,64,704,"BOOKING RECEIPT");
                line(stream,64,688,532,688);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD),13,64,655,"Reference: "+receipt.reference);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,625,"Guest: "+receipt.guestName);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,599,"Room: "+receipt.roomName);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,573,"Dates: "+receipt.checkIn+" to "+receipt.checkOut);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,547,"Booking status: "+receipt.bookingStatus);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,521,"Payment status: "+receipt.paymentStatus);
                line(stream,64,495,532,495);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,468,"Current room total: PHP "+money(receipt.roomTotal));
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,450,"Paid to date: PHP "+money(receipt.paidTotal));
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),11,64,432,"Refunds processed: PHP "+money(receipt.refunded));
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD),13,64,405,"Net paid: PHP "+money(receipt.paidTotal.subtract(receipt.refunded).max(BigDecimal.ZERO)));
                line(stream,64,380,532,380);
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),9,64,352,"This receipt reflects the reservation and payment information currently recorded by LuxeStay.");
                text(stream,new PDType1Font(Standard14Fonts.FontName.HELVETICA),9,64,336,"Keep this receipt for your records. Contact the hotel for tax invoice requirements.");
            }
            doc.save(bytes);return bytes.toByteArray();
        }catch(Exception e){throw new IllegalStateException("Could not generate the booking receipt.",e);}
    }
    private static void text(PDPageContentStream stream,PDType1Font font,float size,float x,float y,String value)throws java.io.IOException{
        stream.beginText();stream.setFont(font,size);stream.newLineAtOffset(x,y);stream.showText(ascii(value));stream.endText();
    }
    private static void line(PDPageContentStream stream,float x1,float y1,float x2,float y2)throws java.io.IOException{stream.moveTo(x1,y1);stream.lineTo(x2,y2);stream.stroke();}
    private static String ascii(String text){return text.codePoints().collect(StringBuilder::new,(b,c)->b.append(c>=32&&c<=126?(char)c:'?'),StringBuilder::append).toString();}
    private static String money(BigDecimal value){return value.setScale(2,java.math.RoundingMode.HALF_UP).toPlainString();}
    private record Receipt(String reference,String guestName,String roomName,LocalDate checkIn,LocalDate checkOut,BigDecimal roomTotal,BigDecimal paidTotal,String bookingStatus,String paymentStatus,BigDecimal refunded){}
}
