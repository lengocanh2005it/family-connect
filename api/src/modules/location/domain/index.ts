// Domain barrel – location module
export { ShareSession } from "./share-session.js";
export {
  FreshnessStatus,
  computeLocationFreshness,
} from "./location-freshness.js";
export type {
  LocationFreshnessInput,
  LocationFreshnessResult,
  LocationSampleData,
} from "./location-freshness.js";
export { evaluatePlaceProximity } from "./place-proximity.js";
