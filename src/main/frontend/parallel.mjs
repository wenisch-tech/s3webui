/**
 * Runs {@code worker(item, index)} for every item, at most {@code limit} at a time, starting them in
 * order. The worker handles its own errors.
 */
export async function runParallel(items, limit, worker) {
  let next = 0;
  const lane = async () => {
    while (next < items.length) {
      const index = next++;
      await worker(items[index], index);
    }
  };
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, lane));
}
