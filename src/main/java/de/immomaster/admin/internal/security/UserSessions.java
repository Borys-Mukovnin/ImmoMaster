package de.immomaster.admin.internal.security;

import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

/**
 * Ends the open sessions of a user (spec 3.3.1, 3.7). Roles, status and password are only read at
 * login, so without this a demoted or deactivated user would keep their old rights in a session
 * that stays in use. An ended session is logged out on its next request.
 */
@Component
public class UserSessions {

  private final SessionRegistry registry;

  UserSessions(SessionRegistry registry) {
    this.registry = registry;
  }

  /**
   * Ends all open sessions of a login.
   *
   * @param login the login
   * @return the number of sessions ended
   */
  public int expireAll(String login) {
    return expireAllExcept(login, null);
  }

  /**
   * Ends all open sessions of a login except one, e.g. the session in which the user just changed
   * their own password.
   *
   * @param login the login
   * @param keepSessionId the session to keep open; null ends all
   * @return the number of sessions ended
   */
  public int expireAllExcept(String login, String keepSessionId) {
    int count = 0;
    for (Object principal : registry.getAllPrincipals()) {
      if (principal instanceof UserDetails user && user.getUsername().equals(login)) {
        for (SessionInformation session : registry.getAllSessions(principal, false)) {
          if (!session.getSessionId().equals(keepSessionId)) {
            session.expireNow();
            count++;
          }
        }
      }
    }
    return count;
  }
}
