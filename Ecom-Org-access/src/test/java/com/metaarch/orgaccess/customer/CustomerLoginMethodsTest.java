package com.metaarch.orgaccess.customer;

import com.metaarch.orgaccess.security.JwtProperties;
import com.metaarch.orgaccess.security.JwtTokenProvider;
import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpStatus.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class CustomerLoginMethodsTest {
  private final JdbcTemplate db=mock(JdbcTemplate.class);
  private final PasswordEncoder passwords=mock(PasswordEncoder.class);
  private final OtpDelivery delivery=mock(OtpDelivery.class);
  private final JwtTokenProvider tokens=mock(JwtTokenProvider.class);
  private final JwtProperties jwt=mock(JwtProperties.class);
  private final CustomerAuthService service=spy(new CustomerAuthService(db,passwords,tokens,jwt,delivery,mock(PlatformTransactionManager.class)));

  @Test void mobilePasswordLookupUsesNormalizedContactAndRejectsUnknownAccount() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(anyString(),anyString(),anyString())).thenReturn(List.of());
    assertThrows(ResponseStatusException.class,()->service.login(new CustomerAuthController.Login("9876543210","wrong")));
    verify(db).queryForList(contains("REGEXP_REPLACE(u.mobile"),eq("919876543210"),eq("9876543210"));
    verify(service).rate("login:9876543210",10);
  }
  @Test void ambiguousMobileCannotChooseAnArbitraryCustomer() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(anyString(),anyString(),anyString())).thenReturn(List.of(Map.of("id",1),Map.of("id",2)));
    assertThrows(ResponseStatusException.class,()->service.login(new CustomerAuthController.Login("+919876543210","wrong")));
    verify(db,never()).queryForObject(contains("SELECT COUNT"),eq(Integer.class),any());
  }
  @Test void emailPasswordLookupRemainsCaseInsensitive() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(anyString(),eq("customer@example.com"))).thenReturn(List.of());
    assertThrows(ResponseStatusException.class,()->service.login(new CustomerAuthController.Login("Customer@Example.com","wrong")));
    verify(db).queryForList(contains("LOWER(u.email)"),eq("customer@example.com"));
  }
  @Test void unsupportedOtpPurposeIsRejectedBeforeDelivery() {
    assertThrows(ResponseStatusException.class,()->service.send(new CustomerAuthController.Send("customer@example.com","FORGED")));
    verifyNoInteractions(db);
  }
  @Test void emailOtpUsesExistingDeliveryAndDoesNotReturnTheCode() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(contains("LOWER(u.email)"),eq("customer@example.com"))).thenReturn(List.of(Map.of("id",1L,"enabled",true,"locked",false,"email_verified",true)));
    when(db.queryForObject(contains("SELECT COUNT"),eq(Integer.class),eq(1L))).thenReturn(1);
    Object result=service.send(new CustomerAuthController.Send("Customer@Example.com","EMAIL_LOGIN"));
    verify(delivery).send(eq("customer@example.com"),matches("[0-9]{6}"),eq("EMAIL_LOGIN"));
    assertTrue(result instanceof Map);
    assertFalse(((Map<?,?>)result).containsKey("code"));
  }
  @Test void unknownEmailOtpCreatesPendingAccountAndSendsCode() {
    doNothing().when(service).rate(anyString(),anyInt());
    Map<String,Object> pendingAccount=new HashMap<>();
    pendingAccount.put("id",1L); pendingAccount.put("password_hash",null); pendingAccount.put("mobile",null);
    pendingAccount.put("enabled",false); pendingAccount.put("locked",false); pendingAccount.put("email_verified",false); pendingAccount.put("full_name","Customer");
    when(db.queryForList(contains("LOWER(u.email)"),eq("new-customer@example.com"))).thenReturn(List.of(),List.of(pendingAccount));
    when(db.queryForObject(contains("SELECT COUNT"),eq(Integer.class),eq(1L))).thenReturn(1);
    when(db.query(contains("SELECT sent_at"),any(org.springframework.jdbc.core.RowMapper.class),eq(1L),eq("EMAIL_LOGIN"))).thenReturn(List.of());
    when(db.queryForMap(contains("SELECT user_id FROM app_customers"),eq(1L))).thenReturn(Map.of("user_id",1L));

    Object challenge=service.send(new CustomerAuthController.Send("New-Customer@example.com","EMAIL_LOGIN"));

    assertTrue(challenge instanceof Map);
    assertTrue(((Map<?,?>)challenge).get("challengeId") instanceof String);
    verify(db).update(contains("INSERT IGNORE INTO app_customers"),any(),eq("new-customer@example.com"),eq("new-customer@example.com"));
    verify(delivery).send(eq("new-customer@example.com"),matches("[0-9]{6}"),eq("EMAIL_LOGIN"));
  }
  @Test void correctEmailOtpActivatesFirstTimeCustomerAndReturnsSession() {
    String challengeId="email-challenge";
    Map<String,Object> pendingAccount=new HashMap<>();
    pendingAccount.put("enabled",false); pendingAccount.put("locked",false); pendingAccount.put("email_verified",false);
    pendingAccount.put("password_hash",null); pendingAccount.put("mobile",null); pendingAccount.put("full_name","Customer");
    when(db.queryForList(contains("pending_signups"),eq(challengeId))).thenReturn(List.of());
    when(db.queryForList(contains("app_customer_otp"),eq(challengeId))).thenReturn(List.of(Map.of("consumed",false,"attempts",0,"expires_at",Timestamp.from(Instant.now().plusSeconds(100)),"code_hash","email-code-hash","user_id",1L,"purpose","EMAIL_LOGIN")));
    when(passwords.matches("123456","email-code-hash")).thenReturn(true);
    when(db.queryForList(contains("SELECT enabled,locked,email_verified"),eq(1L))).thenReturn(List.of(pendingAccount));
    when(db.queryForObject(contains("SELECT COUNT"),eq(Integer.class),eq(1L))).thenReturn(1);
    when(db.queryForObject(contains("SELECT username"),eq(String.class),eq(1L))).thenReturn("new-customer@example.com");
    when(db.queryForMap(contains("BIN_TO_UUID(id)"),eq("new-customer@example.com"))).thenReturn(Map.of("email","new-customer@example.com","name","Customer","role","customer"));
    when(tokens.generateCustomerToken("new-customer@example.com")).thenReturn("signed-token");
    when(jwt.getExpirationMillis()).thenReturn(60000L);

    Object result=service.verify(new CustomerAuthController.Verify(challengeId,"123456"));

    assertTrue(result instanceof Map);
    assertEquals("signed-token",((Map<?,?>)result).get("token"));
    verify(db).update(contains("UPDATE app_customers SET enabled=TRUE,email_verified=TRUE"),eq(1L));
    verify(db).update(contains("INSERT IGNORE INTO app_customer_contacts"),eq(1L));
    verify(db).update(contains("SET consumed=TRUE WHERE id"),eq(challengeId));
  }
  @Test void mobileLoginOtpReturnsCreateAccountValidationForUnknownNumber() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(anyString(),eq("919876543210"),eq("9876543210"))).thenReturn(List.of());

    ResponseStatusException error=assertThrows(ResponseStatusException.class,
        ()->service.send(new CustomerAuthController.Send("9876543210","MOBILE")));

    assertEquals(NOT_FOUND,error.getStatusCode());
    assertTrue(error.getReason().contains("Create an account to continue"));
    verify(delivery,never()).send(anyString(),anyString(),anyString());
  }
  @Test void registeredMobileGetsFeatureUnavailableWhenSmsIsNotConfigured() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(anyString(),eq("919876543210"),eq("9876543210"))).thenReturn(List.of(Map.of("id",1L,"enabled",true,"locked",false,"email_verified",true)));
    when(db.queryForObject(contains("SELECT COUNT"),eq(Integer.class),eq(1L))).thenReturn(1);

    ResponseStatusException error=assertThrows(ResponseStatusException.class,
        ()->service.send(new CustomerAuthController.Send("9876543210","MOBILE")));

    assertEquals(SERVICE_UNAVAILABLE,error.getStatusCode());
    assertTrue(error.getReason().contains("Mobile login is unavailable"));
    verify(delivery,never()).send(anyString(),anyString(),anyString());
  }
  @Test void unverifiedCustomerCannotRequestEmailLoginOtp() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(contains("LOWER(u.email)"),eq("customer@example.com"))).thenReturn(List.of(Map.of("id",1L,"enabled",true,"locked",false,"email_verified",false)));
    when(db.queryForObject(contains("SELECT COUNT"),eq(Integer.class),eq(1L))).thenReturn(1);

    ResponseStatusException error=assertThrows(ResponseStatusException.class,
        ()->service.send(new CustomerAuthController.Send("customer@example.com","EMAIL_LOGIN")));

    assertEquals(FORBIDDEN,error.getStatusCode());
    assertTrue(error.getReason().contains("Verify your email"));
    verify(delivery,never()).send(anyString(),anyString(),anyString());
  }
  @Test void disabledCustomerDoesNotReceiveEmailLoginOtp() {
    doNothing().when(service).rate(anyString(),anyInt());
    when(db.queryForList(contains("LOWER(u.email)"),eq("customer@example.com"))).thenReturn(List.of(Map.of("id",1L,"enabled",false,"locked",false,"email_verified",true)));
    when(db.queryForObject(contains("SELECT COUNT"),eq(Integer.class),eq(1L))).thenReturn(1);
    ResponseStatusException error=assertThrows(ResponseStatusException.class,
        ()->service.send(new CustomerAuthController.Send("customer@example.com","EMAIL_LOGIN")));
    assertEquals(FORBIDDEN,error.getStatusCode());
    verifyNoInteractions(delivery);
  }
  @Test void accountLockedAfterEmailOtpWasSentCannotLogin() {
    when(db.queryForList(contains("pending_signups"),eq("challenge"))).thenReturn(List.of());
    when(db.queryForList(contains("app_customer_otp"),eq("challenge"))).thenReturn(List.of(Map.of("consumed",false,"attempts",0,"expires_at",Timestamp.from(Instant.now().plusSeconds(100)),"code_hash","hash","user_id",1L,"purpose","EMAIL_LOGIN")));
    when(passwords.matches("123456","hash")).thenReturn(true);
    when(db.queryForList(contains("SELECT enabled,locked"),eq(1L))).thenReturn(List.of(Map.of("enabled",true,"locked",true,"email_verified",true)));
    assertThrows(ResponseStatusException.class,()->service.verify(new CustomerAuthController.Verify("challenge","123456")));
    verify(db,never()).update(contains("SET consumed=TRUE WHERE id"),eq("challenge"));
  }
}
