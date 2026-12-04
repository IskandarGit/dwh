import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { SbpStubComponent } from './sbp-stub.component';
import { byTestId, textOf } from './sbp-testing';

describe('SbpStubComponent', () => {
  it('says the screen is not built yet, under the page header of the application', () => {
    TestBed.configureTestingModule({ imports: [SbpStubComponent], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(SbpStubComponent);
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('ui-page-header h1')).not.toBeNull();
    expect(textOf(byTestId(fixture, 'sbp-stub'))).not.toBe('');
  });
});
