// Port + default adapter. Freshness/expiry rules read time from here (server clock), so tests can fake it.
export abstract class Clock {
  abstract now(): Date;
}

export class SystemClock extends Clock {
  now(): Date {
    return new Date();
  }
}
