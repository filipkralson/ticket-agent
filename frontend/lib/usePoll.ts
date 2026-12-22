import { useEffect, useEffectEvent } from "react";

/** Calls task right away and then a second after each finish. Waits on a hidden tab. Ends when task returns false. */
export function usePoll(task: () => Promise<boolean | void>, key: string) {
  const run = useEffectEvent(task);
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout>;
    let stopped = false;
    const loop = async () => {
      const again = document.hidden ? true : await run();
      if (!stopped && again !== false) timer = setTimeout(loop, 1000);
    };
    loop();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [key]);
}
