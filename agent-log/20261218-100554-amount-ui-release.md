<!-- nexxo-fp: b7da77fd -->
# Amount input verification

Codex / GPT-6 investigated missing thousands grouping while typing on the frontend. Local and hosted bundles predated d293325. Only this log was added. No backend changes.

Rebuilt only the Compose web container. Loaded its compiled React bundle in jsdom with synthetic wallet data. Checked each input event from 1 through 10,000.50 including the intermediate decimal point. No payments submitted. The validated local asset is index-DvXT7Nqe.js.
