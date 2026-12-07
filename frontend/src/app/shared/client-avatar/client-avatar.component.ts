import { Component, Input } from '@angular/core';
import { CommonModule } from '@angular/common';
import { initials } from '../../core/format';

@Component({
  selector: 'app-client-avatar',
  standalone: true,
  imports: [CommonModule],
  templateUrl: './client-avatar.component.html',
  styleUrl: './client-avatar.component.css'
})
export class ClientAvatarComponent {

  @Input() name: string | null = null;
  @Input() gender: string | null = null;
  @Input() fallback: string | null = null;
  @Input() size: 'small' | 'medium' | 'large' = 'medium';

  readonly initials = initials;

  get normalizedGender(): 'male' | 'female' | null {
    const value = (this.gender ?? '').trim().toUpperCase();

    if (value === 'MALE') {
      return 'male';
    }

    if (value === 'FEMALE') {
      return 'female';
    }

    return null;
  }

  get displayInitials(): string {
    return initials(this.name, this.fallback || '?');
  }
}