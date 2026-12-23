package com.metaarch.orgaccess.customer;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
public class CustomerAccountController {
  private final CustomerAuthService customers;
  private final JdbcTemplate db;
  private final com.metaarch.orgaccess.security.JwtTokenProvider tokens;
  public CustomerAccountController(CustomerAuthService customers,JdbcTemplate db, com.metaarch.orgaccess.security.JwtTokenProvider tokens) { this.customers=customers;this.db=db;this.tokens=tokens; }
  @GetMapping("/api/customers/me") @PreAuthorize("hasRole('CUSTOMER')")
  public Object me(Authentication auth) { return customers.profile(auth.getName()); }
  @PutMapping("/api/customers/me/name") @PreAuthorize("hasRole('CUSTOMER')")
  public Object name(Authentication auth,@jakarta.validation.Valid @RequestBody Name input) {
    db.update("UPDATE app_customers SET full_name=? WHERE username=?",input.name().trim(),auth.getName());
    return customers.profile(auth.getName());
  }
  @PostMapping("/api/customers/me/support-tickets") @PreAuthorize("hasRole('CUSTOMER')")
  public Object createSupportTicket(Authentication auth,@jakarta.validation.Valid @RequestBody SupportTicket input) {
    UUID customerId=UUID.fromString(db.queryForObject("SELECT BIN_TO_UUID(id) FROM app_customers WHERE username=?",String.class,auth.getName()));
    UUID ticketId=UUID.randomUUID();
    db.update("INSERT INTO customer_support_tickets(id,customer_id,message,status) VALUES(UUID_TO_BIN(?),UUID_TO_BIN(?),?,'OPEN')",
        ticketId.toString(),customerId.toString(),input.message().trim());
    return Map.of("id",ticketId,"status","OPEN","message","Your support request has been submitted.");
  }
  @GetMapping("/api/admin/notification-recipients")
  @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN')")
  public NotificationRecipientPage notificationRecipients(
      @RequestParam(defaultValue="CUSTOMER") String audience,
      @RequestParam(required=false) String location,
      @RequestParam(required=false) String storeId,
      @RequestParam(defaultValue="0") int page,
      @RequestParam(defaultValue="100") int size) {
    if(page<0||size<1||size>500) throw new org.springframework.web.server.ResponseStatusException(
        org.springframework.http.HttpStatus.BAD_REQUEST,"Page must be non-negative and size must be between 1 and 500.");
    String target=audience.trim().toUpperCase(java.util.Locale.ROOT);
    if(!List.of("ALL_USERS","CUSTOMER","LOCATION","STORE","DELIVERY_PARTNER").contains(target))
      throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Unsupported notification audience.");
    if(target.equals("STORE")&&(storeId==null||storeId.isBlank()))
      throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Choose a store for this audience.");
    long customerCount=(target.equals("ALL_USERS")||target.equals("CUSTOMER"))
        ? db.queryForObject("SELECT COUNT(*) FROM app_customers WHERE enabled=TRUE AND locked=FALSE",Long.class) : 0L;
    StaffRecipientQuery staffQuery=target.equals("CUSTOMER")?null:staffRecipientQuery(target,location,storeId);
    long staffCount=staffQuery==null?0L:db.queryForObject(staffQuery.countSql(),Long.class,staffQuery.args().toArray());
    long total=customerCount+staffCount;
    long offset=(long)page*size;
    int customerLimit=(int)Math.max(0,Math.min((long)size,customerCount-offset));
    List<NotificationRecipient> recipients=new java.util.ArrayList<>(size);
    if(customerLimit>0) {
      recipients.addAll(db.query("SELECT BIN_TO_UUID(id) AS id,full_name,LOWER(TRIM(email)) AS email FROM app_customers WHERE enabled=TRUE AND locked=FALSE ORDER BY id LIMIT ? OFFSET ?",
          (rs,row)->new NotificationRecipient(rs.getString("id"),"PUSH",null,rs.getString("email"),rs.getString("full_name")),customerLimit,offset));
    }
    int staffLimit=size-recipients.size();
    if(staffQuery!=null&&staffLimit>0&&offset+customerLimit>=customerCount) {
      long staffOffset=Math.max(0L,offset-customerCount);
      List<Object> args=new java.util.ArrayList<>(staffQuery.args());
      args.add(staffLimit);args.add(staffOffset);
      recipients.addAll(db.query(staffQuery.selectSql(),(rs,row)->new NotificationRecipient(
          java.util.UUID.nameUUIDFromBytes(("staff-user:"+rs.getString("id")).getBytes(StandardCharsets.UTF_8)).toString(),
          "EMAIL",rs.getString("email"),rs.getString("email"),rs.getString("email")),args.toArray()));
    }
    int pages=(int)Math.ceil((double)total/size);
    return new NotificationRecipientPage(recipients,page,size,total,pages);
  }

  private StaffRecipientQuery staffRecipientQuery(String audience,String location,String storeId) {
    java.util.Set<String> roles=switch(audience) {
      case "LOCATION" -> java.util.Set.of("LOCATION_ADMIN","STORE_MANAGER","DELIVERY_PARTNER");
      case "STORE" -> java.util.Set.of("STORE_MANAGER","DELIVERY_PARTNER");
      case "DELIVERY_PARTNER" -> java.util.Set.of("DELIVERY_PARTNER");
      default -> java.util.Set.of("SUPER_ADMIN","GLOBAL_ADMIN","LOCATION_ADMIN","STORE_MANAGER","DELIVERY_PARTNER");
    };
    String roleMarks=String.join(",",java.util.Collections.nCopies(roles.size(),"?"));
    StringBuilder fromWhere=new StringBuilder(" FROM users u LEFT JOIN memberships m ON m.user_id=u.id LEFT JOIN user_roles ur ON ur.user_id=u.id LEFT JOIN roles r ON r.id=COALESCE(m.role_id,ur.role_id) WHERE u.enabled=TRUE AND u.locked=FALSE AND u.status='Active' AND u.email IS NOT NULL AND u.email<>'' AND r.name IN (").append(roleMarks).append(')');
    List<Object> args=new java.util.ArrayList<>(roles);
    if((audience.equals("LOCATION")||audience.equals("DELIVERY_PARTNER"))&&location!=null&&!location.isBlank()&&!location.equalsIgnoreCase("ALL")) {
      fromWhere.append(" AND LOWER(COALESCE(m.location_id,m.store_location,''))=?");args.add(location.trim().toLowerCase(java.util.Locale.ROOT));
    }
    if(audience.equals("STORE")){fromWhere.append(" AND m.store_id=?");args.add(storeId.trim());}
    return new StaffRecipientQuery("SELECT DISTINCT CAST(u.id AS CHAR) AS id,LOWER(TRIM(u.email)) AS email"+fromWhere+" ORDER BY id LIMIT ? OFFSET ?",
        "SELECT COUNT(DISTINCT u.id)"+fromWhere,args);
  }

  private record StaffRecipientQuery(String selectSql,String countSql,List<Object> args) { }
  public record NotificationRecipient(String id,String channel,String recipient,String email,String name) {}
  public record NotificationRecipientPage(List<NotificationRecipient> content,int page,int size,long totalElements,int totalPages) {}
  public record Name(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=120) String name) {}
  public record SupportTicket(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=4000) String message) {}
  @PostMapping("/api/auth/logout")
  public Object logout(@RequestHeader("Authorization") String header) {
    db.update("INSERT IGNORE INTO revoked_tokens(token_hash,expires_at) VALUES(?,?)",hash(header.substring(7)),java.sql.Timestamp.from(tokens.getExpiration(header.substring(7))));
    return Map.of("message","Logged out.");
  }
  public static String hash(String token) {
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
    catch (Exception error) { throw new IllegalStateException(error); }
  }
}
