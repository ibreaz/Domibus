import {Injectable, OnDestroy} from '@angular/core';
import {
  LOCAL_STORAGE_KEY_CURRENT_SESSION,
  SESSION_STORAGE_KEY_EXPIRATION_SHOWN,
  SESSION_STORAGE_KEY_LOGGED_OUT,
  SessionState
} from './SessionState';
import {SessionExpiredDialogComponent} from './session-expired-dialog/session-expired-dialog.component';
import {Router} from '@angular/router';
import {DialogsService} from '../common/dialogs/dialogs.service';
import {DomibusInfoService} from '../common/appinfo/domibusinfo.service';
import {Subscription, timer} from 'rxjs';

/**
 * Service providing operation required for managing sessions.
 *
 * @since 4.2
 * @author Sebastian-Ion TINCU
 * @author Ion Perpegel
 * */
@Injectable()
export class SessionService implements OnDestroy {
  public static readonly DEFAULT_ACTIVITY_KEEP_ALIVE_INTERVAL_MS = 60000;

  extAuthProviderEnabled = false;
  activityKeepAliveIntervalMs = SessionService.DEFAULT_ACTIVITY_KEEP_ALIVE_INTERVAL_MS;
  private timerSubscription: Subscription;
  private lastActivityPingTime = 0;
  private keepAliveInFlight = false;
  private keepAliveCallback: () => Promise<boolean>;
  private activityListenersRegistered = false;
  private readonly activityEvents = ['keydown', 'mousedown', 'click'];
  private readonly boundOnUserActivity = () => this.onUserActivity();

  constructor(private router: Router, private dialogsService: DialogsService,
              private domibusInfoService: DomibusInfoService) {

    this.domibusInfoService.isExtAuthProviderEnabled().then(res => {
      this.extAuthProviderEnabled = res;
    });
  }

  resetCurrentSession() {
    localStorage.setItem(LOCAL_STORAGE_KEY_CURRENT_SESSION, JSON.stringify(SessionState.INACTIVE));
  }

  getCurrentSession(): SessionState {
    const storedSession = localStorage.getItem(LOCAL_STORAGE_KEY_CURRENT_SESSION);
    return storedSession ? JSON.parse(storedSession) : SessionState.INACTIVE;
  }

  updateCurrentSession(session: SessionState): void {
    localStorage.setItem(LOCAL_STORAGE_KEY_CURRENT_SESSION, JSON.stringify(session));
  }

  setExpiredSession(sessionState: SessionState) {
    const currentSession = this.getCurrentSession();
    const prevSession = currentSession;
    this.updateCurrentSession(sessionState);
    console.log('setExpiredSession=', sessionState)
    if (sessionState === SessionState.EXPIRED_INACTIVITY_OR_ERROR) {
      // Only mark the current session as expired when the user is logged in
      if (prevSession === SessionState.ACTIVE) {
        this.showExpirationPopup();
      }
    }
  }

  private refreshUsingSessionState() {
    const session: SessionState = this.getCurrentSession();

    if (session === SessionState.ACTIVE) {
      if ((this.isExtAuthProviderEnabled() && this.router.url.match(/\/logout(\?.*)?$/))
        || (!this.isExtAuthProviderEnabled() && this.router.url.match(/\/login(\?.*)?$/))) {
        this.clearSessionStorage();

        // refresh the router outlet since we logged in another browser tab
        this.refreshRoute();
      }
    } else if (session === SessionState.EXPIRED_INACTIVITY_OR_ERROR || session === SessionState.EXPIRED_LOGGED_OUT) {
      if (this.isExpirationDialogAlreadyShown() || this.isManuallyLoggedOutInThisBrowserTab()) {
        return;
      }
      this.showExpirationPopup();
    }
  }

  private showExpirationPopup() {
    this.setExpirationDialogAlreadyShown();
    this.dialogsService.openAndThen(SessionExpiredDialogComponent, {data: this.getCurrentSession()}).then(data => {
      // refresh the router outlet since we logged out in another browser tab
      this.refreshRoute();
    });
  }

  private setExpirationDialogAlreadyShown() {
    sessionStorage.setItem(SESSION_STORAGE_KEY_EXPIRATION_SHOWN, 'true');
  }

  private isExpirationDialogAlreadyShown() {
    return sessionStorage.getItem(SESSION_STORAGE_KEY_EXPIRATION_SHOWN);
  }

  setManuallyLoggedOutInThisTab() {
    sessionStorage.setItem(SESSION_STORAGE_KEY_LOGGED_OUT, 'true');
  }

  private isManuallyLoggedOutInThisBrowserTab() {
    return sessionStorage.getItem(SESSION_STORAGE_KEY_LOGGED_OUT);
  }

  clearSessionStorage() {
    sessionStorage.removeItem(SESSION_STORAGE_KEY_EXPIRATION_SHOWN);
    sessionStorage.removeItem(SESSION_STORAGE_KEY_LOGGED_OUT);
  }

  private refreshRoute() {
    console.log('session service refreshRoute nav to /')
    this.router.navigate([], {
      skipLocationChange: true, // don't push a new state into history
    });
  }

  isExtAuthProviderEnabled(): boolean {
    return this.extAuthProviderEnabled;
  }

  private onLoginSuccessEvent() {
    this.clearSessionStorage();
  }

  /**
   * Starts periodic cross-tab session state synchronization and registers throttled DOM activity
   * listeners that invoke {@code keepAliveCallback} to extend the server-side session while active.
   */
  checkSessionState(keepAliveCallback?: () => Promise<boolean>) {
    if (keepAliveCallback) {
      this.keepAliveCallback = keepAliveCallback;
    }
    // Login or app initialization just touched the server session; wait a full interval before the first ping
    this.lastActivityPingTime = Date.now();
    this.registerActivityListeners();
    if (this.timerSubscription) {
      this.timerSubscription.unsubscribe();
    }
    this.timerSubscription = timer(0, 3000)
      .subscribe(everyThreeSeconds => this.refreshUsingSessionState());
  }

  private registerActivityListeners() {
    if (this.activityListenersRegistered || typeof document === 'undefined') {
      return;
    }
    // Use capture phase (true) so events are observed even when child components call stopPropagation()
    this.activityEvents.forEach(eventName =>
      document.addEventListener(eventName, this.boundOnUserActivity, true)
    );
    this.activityListenersRegistered = true;
  }

  private unregisterActivityListeners() {
    if (!this.activityListenersRegistered || typeof document === 'undefined') {
      return;
    }
    this.activityEvents.forEach(eventName =>
      document.removeEventListener(eventName, this.boundOnUserActivity, true)
    );
    this.activityListenersRegistered = false;
  }

  /**
   * Throttles UI activity notifications to at most once per {@link activityKeepAliveIntervalMs}
   * so client-side navigation and interaction extend the server-side sliding session timeout
   * without flooding the backend on every input event.
   */
  private onUserActivity() {
    if (this.getCurrentSession() !== SessionState.ACTIVE || !this.keepAliveCallback || this.keepAliveInFlight) {
      return;
    }
    // Ignore input on the login/logout screens
    if (this.router.url.match(/\/(login|logout)(\?.*)?$/)) {
      return;
    }
    const now = Date.now();
    if (now - this.lastActivityPingTime < this.activityKeepAliveIntervalMs) {
      return;
    }
    this.lastActivityPingTime = now;
    this.keepAliveInFlight = true;
    this.keepAliveCallback()
      .catch(() => false)
      .then(() => {
        this.keepAliveInFlight = false;
      });
  }

  ngOnDestroy() {
    this.unregisterActivityListeners();
    if (this.timerSubscription) {
      this.timerSubscription.unsubscribe();
    }
  }
}
