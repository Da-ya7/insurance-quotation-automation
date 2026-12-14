import { DestroyRef, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  Observable,
  Subject,
  catchError,
  merge,
  of,
  switchMap,
  timer,
  map
} from 'rxjs';

import { errorMessage } from './http-error';

export interface Poller {
  refresh(): void;
}

export function startPolling<T>(
  fetch: (background: boolean) => Observable<T>,
  onData: (data: T) => void,
  onError: (message: string) => void,
  intervalMs = 30000
): Poller {
  const destroyRef = inject(DestroyRef);
  const manual = new Subject<boolean>();

  merge(
    timer(0, intervalMs).pipe(
      map(tick => tick > 0)
    ),
    manual
  )
    .pipe(
      switchMap(background =>
        fetch(background).pipe(
          catchError(err => {
            onError(errorMessage(err));
            return of(undefined as T | undefined);
          })
        )
      ),
      takeUntilDestroyed(destroyRef)
    )
    .subscribe(result => {
      if (result !== undefined) {
        onData(result as T);
      }
    });

  return {
    refresh: () => manual.next(false)
  };
}