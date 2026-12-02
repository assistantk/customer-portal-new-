// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpClient } from '@angular/common/http';
import { of } from 'rxjs';
import { AuthService } from './auth.service';
import { environment } from '../../environments/environment';

describe('AuthService login transport', () => {
  let service: AuthService;
  let httpMock: { post: ReturnType<typeof vi.fn>; get: ReturnType<typeof vi.fn> };
  const originalRequireHttpsForLogin = environment.requireHttpsForLogin;

  beforeEach(() => {
    sessionStorage.clear();
    httpMock = {
      post: vi.fn(() => of({ success: true })),
      get: vi.fn(() => of({ success: false }))
    };
    service = new AuthService(httpMock as unknown as HttpClient);
  });

  afterEach(() => {
    environment.requireHttpsForLogin = originalRequireHttpsForLogin;
    vi.unstubAllGlobals();
    sessionStorage.clear();
  });

  it('allows HTTP login without auto-redirect when requireHttpsForLogin is false', () => {
    const replaceSpy = vi.fn();
    vi.stubGlobal('location', {
      href: 'http://10.60.201.195:50014/FreightCodeWeb/#/login',
      replace: replaceSpy
    });
    environment.requireHttpsForLogin = false;

    let resultSuccess = false;
    service.validateUser('SREEJU', 'test@123', 'TKD', 'AbCd23').subscribe((res) => {
      resultSuccess = res.success;
    });

    expect(replaceSpy).not.toHaveBeenCalled();
    expect(httpMock.post).toHaveBeenCalledTimes(1);
    expect(resultSuccess).toBe(true);
  });

  it('allows HTTP login on non-standard ports when requireHttpsForLogin is true', () => {
    const replaceSpy = vi.fn();
    vi.stubGlobal('location', {
      href: 'http://10.60.201.195:50014/FreightCodeWeb/#/login',
      replace: replaceSpy
    });
    environment.requireHttpsForLogin = true;

    let resultSuccess = false;
    service.validateUser('SREEJU', 'test@123', 'TKD', 'AbCd23').subscribe((res) => {
      resultSuccess = res.success;
    });

    expect(replaceSpy).not.toHaveBeenCalled();
    expect(httpMock.post).toHaveBeenCalledTimes(1);
    expect(resultSuccess).toBe(true);
  });

  it('does not redirect standard HTTP login to HTTPS when requireHttpsForLogin is true', () => {
    const replaceSpy = vi.fn();
    vi.stubGlobal('location', {
      href: 'http://portal.example.org/FreightCodeWeb/#/login',
      replace: replaceSpy
    });
    environment.requireHttpsForLogin = true;

    let resultSuccess = false;
    service.validateUser('SREEJU', 'test@123', 'TKD', 'AbCd23').subscribe({
      next: (res) => {
        resultSuccess = res.success;
      }
    });

    expect(replaceSpy).not.toHaveBeenCalled();
    expect(httpMock.post).toHaveBeenCalledTimes(1);
    expect(resultSuccess).toBe(true);
  });
});
