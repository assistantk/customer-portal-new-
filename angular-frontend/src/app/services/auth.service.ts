import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { BehaviorSubject, EMPTY, Observable, catchError, of, tap, throwError } from 'rxjs';
import { API_BASE_URL, getHttpsUpgradeUrl, isSecureApiTransport } from './api-config';
import { environment } from '../../environments/environment';
import { ZoneDivisionService } from './zone-division.service';
import { getDivisionFormSelection } from '../utils/division-codes';

export interface LoginRequest {
  username: string;
  password: string;
  captchaInput: string;
}

export interface CaptchaResponse {
  image: string;
}

export interface RegisterRequest {
  email: string;
  username: string;
  password: string;
  confirmPassword: string;
}

export interface AuthUserData {
  userId: string;
  userName?: string;
  userRole?: string;
  isActive?: string;
  email?: string;
  phoneNumber?: string;
  divisionCode?: string;
  designation?: string;
}

export interface AuthResponse {
  success: boolean;
  message?: string;
  authenticated?: boolean;
  accessDenied?: boolean;
  data?: AuthUserData;
  error?: string;
}

export interface RmsValidatedUserData {
  userId: string;
  userName?: string;
  divisionCode: string;
  designations: string[];
}

export interface RmsValidateUserResponse {
  success: boolean;
  message?: string;
  data?: RmsValidatedUserData;
  error?: string;
}

export interface RmsSelectDesignationResponse {
  success: boolean;
  accessDenied?: boolean;
  message?: string;
  retryAfterSeconds?: number;
  data?: {
    destinationMasked?: string;
    selectedDesignation?: string;
    resendCooldownSeconds?: number;
  };
  error?: string;
}

export interface RmsOtpResendResponse {
  success: boolean;
  message?: string;
  data?: {
    destinationMasked?: string;
    resendCooldownSeconds?: number;
  };
  retryAfterSeconds?: number;
  error?: string;
}

export interface RmsOtpStatusResponse {
  success: boolean;
  message?: string;
  data?: {
    step?: string;
    userId?: string;
    userName?: string;
    divisionCode?: string;
    selectedDesignation?: string;
    destinationMasked?: string;
    resendCooldownSeconds?: number;
  };
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly API = `${API_BASE_URL}/auth`;
  private readonly cachedUserKey = 'customer-portal.authenticated-user';
  private readonly rmsTempUserKey = 'customer-portal.rms-temp-user';
  private currentUserSubject = new BehaviorSubject<AuthUserData | null>(this.readCachedUser());
  public currentUser$ = this.currentUserSubject.asObservable();
  private sessionCheckedSubject = new BehaviorSubject<boolean>(false);
  public sessionChecked$ = this.sessionCheckedSubject.asObservable();

  constructor(
    private http: HttpClient,
    private zoneDivisionService?: ZoneDivisionService
  ) {
    const cachedUser = this.currentUserSubject.value;
    if (cachedUser?.divisionCode && this.zoneDivisionService) {
      const selection = getDivisionFormSelection(cachedUser.divisionCode);
      if (selection) {
        this.zoneDivisionService.setLoginDivision(selection.zone, selection.division);
      }
    }
  }

  public get currentUser(): AuthUserData | null {
    return this.currentUserSubject.value;
  }

  public get activeDivision(): string {
    return this.currentUserSubject.value?.divisionCode || '';
  }

  public get isAuthenticated(): boolean {
    return !!this.currentUserSubject.value;
  }

  public setCurrentUser(user: AuthUserData | null): void {
    this.updateCurrentUser(user);
  }

  public setRmsTempUser(user: RmsValidatedUserData | null): void {
    if (user) {
      sessionStorage.setItem(this.rmsTempUserKey, JSON.stringify(user));
    } else {
      sessionStorage.removeItem(this.rmsTempUserKey);
    }
  }

  public getRmsTempUser(): RmsValidatedUserData | null {
    const raw = sessionStorage.getItem(this.rmsTempUserKey);
    if (!raw) return null;
    try {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object' && parsed.userId && Array.isArray(parsed.designations)) {
        return parsed as RmsValidatedUserData;
      }
    } catch {
      sessionStorage.removeItem(this.rmsTempUserKey);
    }
    return null;
  }

  // ─────────────────────────────────────────────────────────────
  // Multi-step RMS Authentication
  // ─────────────────────────────────────────────────────────────

  /**
   * Step 1: Validate User ID, Password, and Division Code
   */
  validateUser(userId: string, password: string, divisionCode: string, captchaInput: string): Observable<RmsValidateUserResponse> {
    const transportFailure = this.secureLoginTransportFailure<RmsValidateUserResponse>();
    if (transportFailure) {
      return transportFailure;
    }

    return this.http.post<RmsValidateUserResponse>(
      `${this.API}/validate-user`,
      {
        userId: userId.trim().toUpperCase(),
        password: password,
        divisionCode: divisionCode.trim().toUpperCase(),
        captchaInput: captchaInput.trim()
      },
      { withCredentials: true }
    );
  }

  private secureLoginTransportFailure<T>(): Observable<T> | null {
    if (!environment.requireHttpsForLogin) {
      return null;
    }

    if (typeof window !== 'undefined'
        && isSecureApiTransport(window.location.href, this.API)) {
      return null;
    }

    if (typeof window !== 'undefined') {
      const httpsUrl = getHttpsUpgradeUrl(window.location.href);
      if (httpsUrl) {
        window.location.replace(httpsUrl);
        return EMPTY;
      }
    }

    return throwError(() => new Error('Secure HTTPS connection required for login.'));
  }

  /**
   * Step 2: Select Designation & Trigger OTP Generation
   */
  selectDesignation(designation: string): Observable<RmsSelectDesignationResponse> {
    return this.http.post<RmsSelectDesignationResponse>(
      `${this.API}/select-designation`,
      { designation: designation.trim() },
      { withCredentials: true }
    );
  }

  /**
   * Generate OTP function (calls /generate-otp)
   */
  generateOtp(designation: string): Observable<RmsSelectDesignationResponse> {
    return this.http.post<RmsSelectDesignationResponse>(
      `${this.API}/generate-otp`,
      { designation: designation.trim() },
      { withCredentials: true }
    );
  }

  /**
   * Regenerate OTP function (calls /regenerate-otp)
   */
  regenerateOtp(designation?: string): Observable<RmsOtpResendResponse> {
    const payload = designation ? { designation: designation.trim() } : {};
    return this.http.post<RmsOtpResendResponse>(
      `${this.API}/regenerate-otp`,
      payload,
      { withCredentials: true }
    );
  }

  /**
   * Resend OTP with cooldown
   */
  resendOtp(designation?: string): Observable<RmsOtpResendResponse> {
    const payload = designation ? { designation: designation.trim() } : {};
    return this.http.post<RmsOtpResendResponse>(
      `${this.API}/resend-otp`,
      payload,
      { withCredentials: true }
    );
  }

  getOtpStatus(): Observable<RmsOtpStatusResponse> {
    return this.http.get<RmsOtpStatusResponse>(
      `${this.API}/otp-status`,
      { withCredentials: true }
    );
  }

  /**
   * Step 3: Verify OTP and establish authenticated session
   */
  verifyOtp(otp: string): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(
      `${this.API}/verify-otp`,
      { otp: otp.trim() },
      { withCredentials: true }
    ).pipe(
      tap((res) => {
        if (res && res.success && res.data) {
          const tempUser = this.getRmsTempUser();
          const mergedUser: AuthUserData = {
            ...res.data,
            divisionCode: res.data.divisionCode || tempUser?.divisionCode,
            designation: res.data.designation || res.data.userRole
          };
          this.setRmsTempUser(null);
          this.updateCurrentUser(mergedUser);
        }
      })
    );
  }

  // ─────────────────────────────────────────────────────────────
  // Legacy / Common Auth Endpoints
  // ─────────────────────────────────────────────────────────────

  login(req: LoginRequest): Observable<AuthResponse> {
    const transportFailure = this.secureLoginTransportFailure<AuthResponse>();
    if (transportFailure) {
      return transportFailure;
    }

    return this.http.post<AuthResponse>(`${this.API}/login`, {
      userId: req.username.trim(),
      password: req.password,
      captchaInput: req.captchaInput
    }, { withCredentials: true }).pipe(
      tap((res) => {
        if (res && res.success && res.data) {
          this.updateCurrentUser(res.data);
        } else if (res && res.success) {
          this.updateCurrentUser({ userId: req.username.trim() });
        }
      })
    );
  }

  getCaptcha(): Observable<CaptchaResponse> {
    return this.http.get<CaptchaResponse>(`${this.API}/captcha`, { withCredentials: true });
  }

  logout(): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.API}/logout`, {}, { withCredentials: true }).pipe(
      tap((res) => {
        if (res && res.success) {
          this.setRmsTempUser(null);
          this.updateCurrentUser(null);
          this.zoneDivisionService?.reset();
          try {
            sessionStorage.removeItem('customer.registration.duplicateUpdateContext');
          } catch (_) {}
        }
      }),
      catchError((error: HttpErrorResponse) => {
        this.setRmsTempUser(null);
        this.updateCurrentUser(null);
        this.zoneDivisionService?.reset();
        try {
          sessionStorage.removeItem('customer.registration.duplicateUpdateContext');
        } catch (_) {}
        return throwError(() => error);
      })
    );
  }

  checkSession(): Observable<AuthResponse> {
    return this.http.get<AuthResponse>(`${this.API}/session`, { withCredentials: true }).pipe(
      tap((res) => {
        this.sessionCheckedSubject.next(true);
        if (res && res.authenticated && res.data) {
          this.updateCurrentUser(res.data);
        } else {
          this.updateCurrentUser(null);
        }
      }),
      catchError((error: HttpErrorResponse) => {
        this.sessionCheckedSubject.next(true);
        if (error.status === 401) {
          this.updateCurrentUser(null);
        }
        return of({ success: false, authenticated: false });
      })
    );
  }

  register(req: RegisterRequest): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.API}/register`, req, { withCredentials: true });
  }

  handleAuthExpired(superseded = false): void {
    this.setRmsTempUser(null);
    this.updateCurrentUser(null);
    if (superseded) {
      try {
        sessionStorage.setItem('auth_logout_reason', 'Your session has been terminated because this account was logged in from another device.');
      } catch (_) {}
    }
  }

  private updateCurrentUser(user: AuthUserData | null): void {
    this.currentUserSubject.next(user);
    if (user) {
      sessionStorage.setItem(this.cachedUserKey, JSON.stringify(user));
      if (user.divisionCode && this.zoneDivisionService) {
        const selection = getDivisionFormSelection(user.divisionCode);
        if (selection) {
          this.zoneDivisionService.setLoginDivision(selection.zone, selection.division);
        }
      }
    } else {
      sessionStorage.removeItem(this.cachedUserKey);
      this.zoneDivisionService?.reset();
    }
  }

  private readCachedUser(): AuthUserData | null {
    const cachedUser = sessionStorage.getItem(this.cachedUserKey);
    if (!cachedUser) {
      return null;
    }

    try {
      const user: unknown = JSON.parse(cachedUser);
      if (user && typeof user === 'object' && 'userId' in user && typeof user.userId === 'string') {
        return user as AuthUserData;
      }
    } catch (error) {
      if (!(error instanceof SyntaxError)) {
        throw error;
      }
    }

    sessionStorage.removeItem(this.cachedUserKey);
    return null;
  }
}
