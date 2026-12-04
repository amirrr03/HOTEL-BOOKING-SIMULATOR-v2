package ph.luxestay.api.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
public class ReschedulePaymentScheduler {
    private final JdbcTemplate jdbc;
    private final PayMongoGateway gateway;
    private final PayMongoWebhookService webhooks;

    public ReschedulePaymentScheduler(JdbcTemplate jdbc,PayMongoGateway gateway,PayMongoWebhookService webhooks){this.jdbc=jdbc;this.gateway=gateway;this.webhooks=webhooks;}

    @Scheduled(fixedDelayString="${app.reschedule.expiry-poll-ms:30000}")
    public void expireDue(){
        List<Task> tasks=jdbc.query("select id,provider_checkout_session_id from reschedule_adjustment where status='PENDING' and expires_at<=now() order by expires_at limit 20",(rs,n)->new Task(rs.getObject(1,UUID.class),rs.getString(2)));
        for(Task task:tasks){
            if(task.sessionId==null){jdbc.update("update reschedule_adjustment set status='EXPIRED',updated_at=now() where id=? and status='PENDING'",task.id);continue;}
            try{
                gateway.expireCheckout(task.sessionId);
                String status=gateway.checkoutStatus(task.sessionId);
                if("paid".equalsIgnoreCase(status))webhooks.reconcilePaidSession(gateway.getCheckout(task.sessionId));
                else if("expired".equalsIgnoreCase(status)||"failed".equalsIgnoreCase(status))jdbc.update("update reschedule_adjustment set status='EXPIRED',updated_at=now() where id=? and status='PENDING'",task.id);
                else jdbc.update("update reschedule_adjustment set expires_at=now()+interval '15 minutes',updated_at=now() where id=? and status='PENDING'",task.id);
            }catch(RuntimeException e){jdbc.update("update reschedule_adjustment set expires_at=now()+interval '15 minutes',updated_at=now() where id=? and status='PENDING'",task.id);}
        }
    }
    private record Task(UUID id,String sessionId){}
}
