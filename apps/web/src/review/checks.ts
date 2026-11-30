import type { Check } from '../api/engine'

/** The name of the check that compares the certificate's dates with the trip's (UC22) */
export const DATES_CHECK = 'certificate-dates'

/** The form fields that the failed checks name, to label them */
export function failedFields(checks: Check[]): Set<string> {
  return new Set(checks.filter((c) => !c.passed).flatMap((c) => c.fields))
}

/** Whether the certificate's dates check failed, which asks the reviewer to confirm the dates */
export function datesFailed(checks: Check[]): boolean {
  return checks.some((c) => c.name === DATES_CHECK && !c.passed)
}
