import type { Session } from './api';
import { PilotOperator, PilotResumeReviewer } from './PilotStaff';
import { ResolutionWorkspace } from './ResolutionViews';
import { StaffWorkspace } from './StaffWorkspace';

export default function StaffRoutes({ session }: { session: Session }) {
  const has = (role: string) => session.authorities.includes(role);
  if (has('ROLE_PILOT_OPERATOR')) return <PilotOperator />;
  if (has('ROLE_PILOT_RESUME_REVIEWER')) return <PilotResumeReviewer />;
  if (has('ROLE_RESOLVER') || has('ROLE_RESOLUTION_REVIEWER')) {
    return <ResolutionWorkspace resolver={has('ROLE_RESOLVER')} />;
  }
  return <StaffWorkspace canAuthor={has('ROLE_MARKET_AUTHOR')} />;
}
