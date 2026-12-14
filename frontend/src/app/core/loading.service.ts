import { Injectable, signal } from '@angular/core';
import { HttpContextToken } from '@angular/common/http';

export const SKIP_GLOBAL_LOADING =
  new HttpContextToken<boolean>(() => false);

@Injectable({
  providedIn: 'root'
})
export class LoadingService {
  private activeLoads = 0;

  readonly isLoading = signal(false);

  startLoading(): void {
    this.activeLoads++;
    this.isLoading.set(true);
  }

  stopLoading(): void {
    this.activeLoads = Math.max(0, this.activeLoads - 1);
    this.isLoading.set(this.activeLoads > 0);
  }
}