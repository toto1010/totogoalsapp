import re, sys
from playwright.sync_api import sync_playwright
U='http://localhost:8090'
with sync_playwright() as p:
    b=p.chromium.launch(); pg=b.new_page(); errs=[]
    pg.on('pageerror',lambda e:errs.append(str(e))); pg.on('requestfailed',lambda r:errs.append(r.url))
    loads=[]; pg.on('load',lambda *_:loads.append(1))
    pg.goto(U+'/'); assert pg.evaluate('typeof htmx')=='object'; print('E2E htmx loaded')
    pg.click('text=Add your first goal'); pg.fill('[name=title]','Test subs'); pg.select_option('[name=categoryId]',label='Growth'); pg.click('.actions button')
    pg.wait_for_selector('.message.error'); print('E2E error shown:',pg.inner_text('.message.error'), pg.input_value('[name=title]'))
    pg.check('[value=SUBGOALS]'); assert not pg.is_visible('[name=targetValue]'); pg.check('[value=NUMBER]')
    pg.fill('[name=targetValue]','1000'); pg.fill('[name=unit]','subs'); pg.click('.actions button'); pg.wait_for_url(re.compile(r'/goals/\d+$')); print('E2E goal created',pg.url)
    pg.fill('[name=body]','hello'); pg.fill('[name=value]','12'); pg.click('text=Save check-in'); pg.wait_for_selector('text=Check-in saved.'); print('E2E figures',pg.inner_text('.big-progress .figures'))
    pg.fill('.add [name=title]','Publish'); pg.click('.add button'); pg.wait_for_selector('.tick'); 
    pg.click('nav >> text=Today'); pg.wait_for_selector('.tick[aria-pressed=false]'); pg.click('.tick'); pg.wait_for_selector('.tick[aria-pressed=true]'); print('E2E ticked')
    pg.click('nav >> text=Year'); pg.wait_for_selector('.today-line'); print('E2E year',pg.inner_text('.goal-line').replace('\n',' | '))
    pg.reload(); print('E2E full loads',len(loads),'errors',errs); assert not errs
