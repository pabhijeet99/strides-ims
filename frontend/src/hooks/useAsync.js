import { useCallback, useEffect, useRef, useState } from 'react'
import { apiErrorMessage } from '../api/errors.js'

/** Runs an async loader whenever deps change; ignores stale responses. */
export function useAsync(loader, deps = []) {
  const [state, setState] = useState({ data: null, loading: true, error: null })
  const seq = useRef(0)
  const run = useCallback(() => {
    const id = ++seq.current
    setState((s) => ({ ...s, loading: true, error: null }))
    return Promise.resolve()
      .then(loader)
      .then((data) => { if (id === seq.current) setState({ data, loading: false, error: null }) })
      .catch((e) => { if (id === seq.current) setState({ data: null, loading: false, error: apiErrorMessage(e) }) })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps)
  useEffect(() => { run() }, [run])
  return { ...state, reload: run }
}
