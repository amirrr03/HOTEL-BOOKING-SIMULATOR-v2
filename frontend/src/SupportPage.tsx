import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { api } from './api'

export default function SupportPage(){
  const [values,setValues]=useState({email:'',subject:'',message:'',bookingReference:''})
  const send=useMutation({mutationFn:()=>api.createSupportTicket({...values,bookingReference:values.bookingReference||undefined})})
  return <main className="auth-page section-wrap"><section className="auth-card"><p className="eyebrow eyebrow-dark">WE’RE HERE TO HELP</p><h1>Contact <em>the team.</em></h1><p className="auth-intro">Send your question to the LuxeStay Cebu team. Include your booking reference if your request is about a stay.</p>{send.isSuccess?<div className="auth-message">Your request was received. Reference: {send.data.ticketId}</div>:<form className="auth-form" onSubmit={e=>{e.preventDefault();send.mutate()}}><label>Email<input required type="email" maxLength={254} value={values.email} onChange={e=>setValues({...values,email:e.target.value})}/></label><label>Booking reference (optional)<input maxLength={40} value={values.bookingReference} onChange={e=>setValues({...values,bookingReference:e.target.value})}/></label><label>Subject<input required maxLength={160} value={values.subject} onChange={e=>setValues({...values,subject:e.target.value})}/></label><label>How can we help?<textarea required maxLength={8000} rows={6} value={values.message} onChange={e=>setValues({...values,message:e.target.value})}/></label>{send.isError&&<p role="alert" className="auth-error">{send.error.message}</p>}<button className="auth-submit" disabled={send.isPending}>{send.isPending?'Sending…':'Send request'}</button></form>}</section></main>
}
