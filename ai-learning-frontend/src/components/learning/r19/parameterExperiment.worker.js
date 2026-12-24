import { calculateParameterExperiment } from './parameterExperiment.js'

self.addEventListener('message', ({ data }) => {
  const { config, values, limits } = data
  try {
    self.postMessage({ outputs: calculateParameterExperiment(config, values, limits) })
  } catch (error) {
    self.postMessage({ code: typeof error.code === 'string' ? error.code : 'INVALID_STRUCTURE' })
  }
})

