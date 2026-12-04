package ph.luxestay.api.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Component
public class RefundScheduler {
    private final JdbcTemplate jdbc;
    private final PayMongoGateway gateway;
    private final int maxAttempts;
    private final PaymentAuditLog paymentAudit;
    public RefundScheduler(JdbcTemplate jdbc,PayMongoGateway gateway,PaymentAuditLog paymentAudit,@Value("${app.refunds.max-attempts:5}") int maxAttempts){this.jdbc=jdbc;this.gateway=gateway;this.paymentAudit=paymentAudit;this.maxAttempts=maxAttempts;}

    @Scheduled(fixedDelayString="${app.refunds.poll-ms:15000}")
    public void process(){
        List<RefundTask> due=jdbc.query("select r.id,r.booking_id,r.payment_id,r.amount,r.reason,r.idempotency_key,coalesce(r.provider_payment_id,p.provider_payment_id) as provider_payment_id,b.reference from refund r join booking_payment p on p.id=r.payment_id join booking b on b.id=r.booking_id where r.status='PENDING' and r.next_attempt_at<=now() and r.attempts<? and (p.provider='PAYMONGO' or r.provider_payment_id is not null) order by r.created_at limit 20",(rs,n)->new RefundTask(rs.getObject("id",UUID.class),rs.getObject("booking_id",UUID.class),rs.getObject("payment_id",UUID.class),rs.getBigDecimal("amount"),rs.getString("reason"),rs.getString("idempotency_key"),rs.getString("provider_payment_id"),rs.getString("reference")),maxAttempts);
        for(RefundTask task:due){
            if(jdbc.update("update refund set status='PROCESSING',attempts=attempts+1,updated_at=now() where id=? and status='PENDING'",task.id)!=1)continue;
            if(task.providerPaymentId==null||task.providerPaymentId.isBlank()){fail(task,"payment_reference_missing","SYSTEM");continue;}
            try{
                long cents=task.amount.movePointRight(2).setScale(0,RoundingMode.UNNECESSARY).longValueExact();
                var result=gateway.createRefund(task.providerPaymentId,cents,task.reason+" · booking "+task.reference,task.idempotencyKey);
                if("failed".equalsIgnoreCase(result.status()))fail(task,"provider_rejected","PAYMONGO");
                else {
                    jdbc.update("update refund set provider_refund_id=?,status='PROCESSING',updated_at=now(),last_error_code=null where id=?",result.id(),task.id);
                    paymentAudit.record(task.bookingId,task.paymentId,"REFUND_SUBMITTED","PAYMONGO",null,result.id(),task.amount,null);
                }
            }catch(Exception e){
                int attempts=jdbc.queryForObject("select attempts from refund where id=?",Integer.class,task.id);
                if(attempts>=maxAttempts)fail(task,e.getClass().getSimpleName(),"SYSTEM");
                else jdbc.update("update refund set status='PENDING',next_attempt_at=now()+(? * interval '1 second'),updated_at=now(),last_error_code=? where id=?",Math.min(3600,30L*(1L<<Math.min(attempts,7))),e.getClass().getSimpleName().substring(0,Math.min(64,e.getClass().getSimpleName().length())),task.id);
            }
        }
    }
    private void fail(RefundTask task,String code,String actorType){
        if(jdbc.update("update refund set status='FAILED',last_error_code=?,updated_at=now() where id=? and status='PROCESSING'",code,task.id)==0)return;
        Long succeeded=jdbc.queryForObject("select count(*) from refund where payment_id=? and status='SUCCEEDED'",Long.class,task.paymentId);
        jdbc.update("update booking_payment set status=?,updated_at=now() where id=?",succeeded!=null&&succeeded>0?"PARTIALLY_REFUNDED":"PAID",task.paymentId);
        paymentAudit.record(task.bookingId,task.paymentId,"REFUND_FAILED",actorType,null,task.providerPaymentId,task.amount,code);
    }
    private record RefundTask(UUID id,UUID bookingId,UUID paymentId,java.math.BigDecimal amount,String reason,String idempotencyKey,String providerPaymentId,String reference){}
}
